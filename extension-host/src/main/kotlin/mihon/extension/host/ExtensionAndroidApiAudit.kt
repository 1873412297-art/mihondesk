package mihon.extension.host

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.util.zip.ZipInputStream

data class AndroidApiAuditReport(
    val missingClasses: Set<String> = emptySet(),
    val missingMethods: Set<String> = emptySet(),
    val missingFields: Set<String> = emptySet(),
) {
    val isClean: Boolean
        get() = missingClasses.isEmpty() && missingMethods.isEmpty() && missingFields.isEmpty()

    fun summary(limit: Int = 20): String {
        val parts = mutableListOf<String>()
        if (missingClasses.isNotEmpty()) {
            parts += "classes=${missingClasses.sorted().take(limit)}"
        }
        if (missingMethods.isNotEmpty()) {
            parts += "methods=${missingMethods.sorted().take(limit)}"
        }
        if (missingFields.isNotEmpty()) {
            parts += "fields=${missingFields.sorted().take(limit)}"
        }
        return parts.joinToString("; ")
    }
}

/**
 * Audits compiled extension bytecode against the host's `android.*` / `androidx.*` shims without
 * executing static initializers, catching missing classes, methods, or fields before runtime.
 */
object ExtensionAndroidApiAudit {

    private data class MemberRef(val owner: String, val name: String, val descriptor: String)

    private data class HostClassSummary(
        val superName: String?,
        val interfaces: List<String>,
        val methods: Set<String>,
        val fields: Set<String>,
    )

    fun auditJars(
        jars: Collection<ByteArray>,
        hostClassLoader: ClassLoader = ExtensionAndroidApiAudit::class.java.classLoader,
    ): AndroidApiAuditReport {
        val classBytes = mutableListOf<ByteArray>()
        for (jar in jars) {
            ZipInputStream(jar.inputStream()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    if (!entry.isDirectory && entry.name.endsWith(".class")) {
                        classBytes += input.readBytes()
                    }
                }
            }
        }
        return auditClasses(classBytes, hostClassLoader)
    }

    fun auditClasses(
        classes: Collection<ByteArray>,
        hostClassLoader: ClassLoader = ExtensionAndroidApiAudit::class.java.classLoader,
    ): AndroidApiAuditReport {
        val definedInExtension = linkedSetOf<String>()
        val referencedClasses = linkedSetOf<String>()
        val referencedMethods = linkedSetOf<MemberRef>()
        val referencedFields = linkedSetOf<MemberRef>()
        for (bytes in classes) {
            collectReferences(bytes, definedInExtension, referencedClasses, referencedMethods, referencedFields)
        }
        val cache = HashMap<String, HostClassSummary?>()
        val missingClasses = linkedSetOf<String>()
        for (owner in referencedClasses) {
            if (owner in definedInExtension) continue
            if (resolveHostClass(owner, hostClassLoader, cache) == null) {
                missingClasses += owner
            }
        }
        val missingMethods = linkedSetOf<String>()
        for (ref in referencedMethods) {
            if (ref.owner in definedInExtension || ref.owner in missingClasses) continue
            if (!hasMember(ref.owner, "${ref.name}${ref.descriptor}", isMethod = true, hostClassLoader, cache)) {
                missingMethods += "${ref.owner}.${ref.name}${ref.descriptor}"
            }
        }
        val missingFields = linkedSetOf<String>()
        for (ref in referencedFields) {
            if (ref.owner in definedInExtension || ref.owner in missingClasses) continue
            if (!hasMember(ref.owner, "${ref.name}:${ref.descriptor}", isMethod = false, hostClassLoader, cache)) {
                missingFields += "${ref.owner}.${ref.name}:${ref.descriptor}"
            }
        }
        return AndroidApiAuditReport(missingClasses, missingMethods, missingFields)
    }

    private fun collectReferences(
        bytes: ByteArray,
        definedInExtension: MutableSet<String>,
        referencedClasses: MutableSet<String>,
        referencedMethods: MutableSet<MemberRef>,
        referencedFields: MutableSet<MemberRef>,
    ) {
        ClassReader(bytes).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visit(
                    version: Int,
                    access: Int,
                    name: String,
                    signature: String?,
                    superName: String?,
                    interfaces: Array<out String>?,
                ) {
                    definedInExtension += name
                    recordIfAndroid(superName, referencedClasses)
                    interfaces?.forEach { recordIfAndroid(it, referencedClasses) }
                }

                override fun visitMethod(
                    access: Int,
                    name: String,
                    descriptor: String,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
                    override fun visitTypeInsn(opcode: Int, type: String) {
                        recordIfAndroid(unwrapTypeName(type), referencedClasses)
                    }

                    override fun visitMethodInsn(
                        opcode: Int,
                        owner: String,
                        name: String,
                        descriptor: String,
                        isInterface: Boolean,
                    ) {
                        val unwrapped = unwrapTypeName(owner)
                        if (isAndroidInternalName(unwrapped)) {
                            referencedClasses += unwrapped
                            referencedMethods += MemberRef(unwrapped, name, descriptor)
                        }
                    }

                    override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                        val unwrapped = unwrapTypeName(owner)
                        if (isAndroidInternalName(unwrapped)) {
                            referencedClasses += unwrapped
                            referencedFields += MemberRef(unwrapped, name, descriptor)
                        }
                    }
                }
            },
            ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
        )
    }

    private fun hasMember(
        owner: String,
        key: String,
        isMethod: Boolean,
        loader: ClassLoader,
        cache: MutableMap<String, HostClassSummary?>,
    ): Boolean {
        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(owner)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!visited.add(current)) continue
            val summary = resolveHostClass(current, loader, cache) ?: continue
            val members = if (isMethod) summary.methods else summary.fields
            if (key in members) return true
            summary.superName?.let { queue.addLast(it) }
            summary.interfaces.forEach { queue.addLast(it) }
        }
        return false
    }

    private fun resolveHostClass(
        internalName: String,
        loader: ClassLoader,
        cache: MutableMap<String, HostClassSummary?>,
    ): HostClassSummary? = cache.getOrPut(internalName) {
        val stream = loader.getResourceAsStream("$internalName.class")
            ?: ClassLoader.getSystemResourceAsStream("$internalName.class")
            ?: return@getOrPut null
        val methods = HashSet<String>()
        val fields = HashSet<String>()
        var superName: String? = null
        var interfaces: List<String> = emptyList()
        stream.use { input ->
            ClassReader(input).accept(
                object : ClassVisitor(Opcodes.ASM9) {
                    override fun visit(
                        version: Int,
                        access: Int,
                        name: String,
                        signature: String?,
                        sName: String?,
                        ifaces: Array<out String>?,
                    ) {
                        superName = sName
                        interfaces = ifaces?.toList().orEmpty()
                    }

                    override fun visitMethod(
                        access: Int,
                        name: String,
                        descriptor: String,
                        signature: String?,
                        exceptions: Array<out String>?,
                    ): MethodVisitor? {
                        methods += "$name$descriptor"
                        return null
                    }

                    override fun visitField(
                        access: Int,
                        name: String,
                        descriptor: String,
                        signature: String?,
                        value: Any?,
                    ): FieldVisitor? {
                        fields += "$name:$descriptor"
                        return null
                    }
                },
                ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES,
            )
        }
        HostClassSummary(superName, interfaces, methods, fields)
    }

    private fun recordIfAndroid(type: String?, into: MutableSet<String>) {
        if (type != null && isAndroidInternalName(type)) into += type
    }

    private fun isAndroidInternalName(type: String): Boolean =
        type.startsWith("android/") || type.startsWith("androidx/")

    private fun unwrapTypeName(type: String): String {
        var current = type
        while (current.startsWith("[")) current = current.substring(1)
        if (current.startsWith("L") && current.endsWith(";")) {
            current = current.substring(1, current.length - 1)
        }
        return current
    }
}
