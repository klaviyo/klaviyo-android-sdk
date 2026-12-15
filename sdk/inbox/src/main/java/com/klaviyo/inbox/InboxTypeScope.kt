package com.klaviyo.inbox

/**
 * Which stored message types a read or write applies to.
 *
 * A row stores its type as the raw string it arrived with. A scope that names
 * [InboxMessageType.UNKNOWN] matches every row whose type is not one the SDK knows, so nothing is
 * rewritten when the SDK learns a type.
 *
 * Naming every type is the same scope as naming none, since both match every row, including one
 * whose type string the SDK doesn't know.
 *
 * @property named The raw type strings of the known types the scope names
 * @property includeUnknown Whether rows of a type the SDK doesn't know match
 */
internal class InboxTypeScope private constructor(
    val named: List<String>,
    val includeUnknown: Boolean
) {
    /**
     * True when the scope matches every row: it names every known type and includes the rest
     */
    val matchesAll: Boolean get() = includeUnknown && named.containsAll(KNOWN_TYPES)

    /**
     * The scope as a stable string: `*` for every type, `none` for no type, otherwise the sorted
     * names. Equal scopes give equal keys, so a cursor can bind to it.
     */
    val key: String
        get() = when {
            matchesAll -> ALL_KEY
            named.isEmpty() && !includeUnknown -> NONE_KEY
            else -> (named + listOfNotNull(UNKNOWN_KEY.takeIf { includeUnknown }))
                .sorted()
                .joinToString(",")
        }

    companion object {
        private const val ALL_KEY = "*"
        private const val NONE_KEY = "none"
        private const val UNKNOWN_KEY = "unknown"

        /**
         * The raw type strings the SDK has a case for
         */
        val KNOWN_TYPES = listOf(InboxMessageEntity.TYPE_PUSH)

        val ALL = InboxTypeScope(KNOWN_TYPES, includeUnknown = true)

        /**
         * @param types The host's types, where null means every type
         */
        fun of(types: Set<InboxMessageType>?): InboxTypeScope {
            if (types == null || types.containsAll(InboxMessageType.values().toList())) return ALL
            return InboxTypeScope(
                named = types.mapNotNull { it.rawValue() }.distinct(),
                includeUnknown = InboxMessageType.UNKNOWN in types
            )
        }

        private fun InboxMessageType.rawValue(): String? = when (this) {
            InboxMessageType.PUSH -> InboxMessageEntity.TYPE_PUSH
            InboxMessageType.UNKNOWN -> null
        }
    }
}
