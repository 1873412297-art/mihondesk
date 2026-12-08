package mihon.desktop.category

/** User-created categories eligible for assignment when adding or organizing a manga. */
fun selectableUserCategories(categories: List<DesktopCategory>): List<DesktopCategory> =
    categories.filter { it.id > 0L && it.name.isNotBlank() }.sortedBy { it.order }

/** Returns pre-checked category ids that still exist in [userCategories]. */
fun initialCategorySelection(
    assignedCategoryIds: Collection<Long>,
    userCategories: List<DesktopCategory>,
): Set<Long> {
    if (assignedCategoryIds.isEmpty() || userCategories.isEmpty()) return emptySet()
    val validIds = userCategories.mapTo(HashSet(userCategories.size)) { it.id }
    return assignedCategoryIds.filterTo(LinkedHashSet()) { it in validIds }
}

/** True when adding a non-favorite manga should open the category picker before saving. */
fun shouldPromptCategoriesOnAdd(
    isAlreadyFavorite: Boolean,
    categories: List<DesktopCategory>,
): Boolean = !isAlreadyFavorite && selectableUserCategories(categories).isNotEmpty()
