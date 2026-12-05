package com.nikhil.sentinelx.autofill

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId

/** One autofillable field: where it is, and (during a save) what the user typed. */
data class ParsedField(val id: AutofillId, val value: String?)

data class ParsedForm(
    val usernameFields: List<ParsedField>,
    val passwordFields: List<ParsedField>,
    val webDomain: String?
) {
    val fillable: Boolean get() = usernameFields.isNotEmpty() || passwordFields.isNotEmpty()

    /**
     * The username field a fill should target: the last username-ish field
     * that appears *before* the first password field (login forms put them in
     * that order), falling back to the first candidate anywhere.
     */
    fun usernameForFill(orderedKinds: List<Pair<FieldKind, ParsedField>>): ParsedField? {
        var beforePassword: ParsedField? = null
        for ((kind, field) in orderedKinds) {
            when (kind) {
                FieldKind.USERNAME -> beforePassword = field
                FieldKind.PASSWORD -> return beforePassword ?: usernameFields.firstOrNull()
                else -> Unit
            }
        }
        return usernameFields.firstOrNull()
    }
}

enum class FieldKind { USERNAME, PASSWORD, OTHER }

/**
 * Walks an [AssistStructure] and finds the login fields, using the layers a
 * form can carry, most explicit first: autofill hints set by the app, the
 * HTML attributes browsers forward, the keyboard input type, and finally the
 * view's own id/hint text. The classification core is a pure function over
 * primitives so the unit tests can pin it without framework classes.
 */
object AutofillParser {

    /** The full traversal result: form plus the document order of its fields. */
    data class Result(val form: ParsedForm, val ordered: List<Pair<FieldKind, ParsedField>>)

    fun parse(structure: AssistStructure): Result {
        val users = mutableListOf<ParsedField>()
        val passes = mutableListOf<ParsedField>()
        val ordered = mutableListOf<Pair<FieldKind, ParsedField>>()
        var domain: String? = null

        for (i in 0 until structure.windowNodeCount) {
            walk(structure.getWindowNodeAt(i).rootViewNode) { node ->
                if (domain == null && !node.webDomain.isNullOrBlank()) domain = node.webDomain

                val id = node.autofillId ?: return@walk
                // Only text fields can be filled through the framework.
                if (node.autofillType != View.AUTOFILL_TYPE_TEXT) return@walk

                val htmlAttrs = node.htmlInfo?.attributes?.map {
                    (it.first ?: "") to (it.second ?: "")
                } ?: emptyList()
                val kind = classify(
                    hints = node.autofillHints?.toList() ?: emptyList(),
                    inputType = node.inputType,
                    idEntry = node.idEntry,
                    hintText = node.hint,
                    htmlTag = node.htmlInfo?.tag,
                    htmlAttrs = htmlAttrs
                )
                if (kind != FieldKind.OTHER) {
                    val value = node.autofillValue?.takeIf { it.isText }?.textValue?.toString()
                        ?: node.text?.toString()
                    val field = ParsedField(id, value?.takeIf { it.isNotBlank() })
                    ordered += kind to field
                    if (kind == FieldKind.USERNAME) users += field else passes += field
                }
            }
        }
        return Result(ParsedForm(users, passes, domain), ordered)
    }

    private fun walk(node: AssistStructure.ViewNode, visit: (AssistStructure.ViewNode) -> Unit) {
        visit(node)
        for (i in 0 until node.childCount) walk(node.getChildAt(i), visit)
    }

    // ── Pure classification core ─────────────────────────────────────────────

    private val PASSWORD_WORDS = listOf("password", "passwort", "passcode", "pswd", "pwd", "pass")
    private val USERNAME_WORDS = listOf("username", "user_name", "user", "email", "e-mail", "mail", "login", "account")

    fun classify(
        hints: List<String>,
        inputType: Int,
        idEntry: String?,
        hintText: String?,
        htmlTag: String?,
        htmlAttrs: List<Pair<String, String>>
    ): FieldKind {
        // 1. Explicit autofill hints — the app told us.
        val joinedHints = hints.joinToString(" ").lowercase()
        if (joinedHints.isNotBlank()) {
            if ("password" in joinedHints) return FieldKind.PASSWORD
            if ("username" in joinedHints || "email" in joinedHints) return FieldKind.USERNAME
        }

        // 2. HTML attributes — the browser told us.
        if (htmlTag.equals("input", ignoreCase = true)) {
            val attrs = htmlAttrs.associate { it.first.lowercase() to it.second.lowercase() }
            when (attrs["type"]) {
                "password" -> return FieldKind.PASSWORD
                "email" -> return FieldKind.USERNAME
                "text", "", null -> {
                    val nameLike = (attrs["name"].orEmpty()) + " " + (attrs["id"].orEmpty()) +
                            " " + (attrs["autocomplete"].orEmpty())
                    if (PASSWORD_WORDS.any { it in nameLike }) return FieldKind.PASSWORD
                    if (USERNAME_WORDS.any { it in nameLike }) return FieldKind.USERNAME
                }
                else -> return FieldKind.OTHER   // checkbox, submit, hidden…
            }
        }

        // 3. Keyboard input type — how the field masks/behaves.
        val clazz = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (clazz == InputType.TYPE_CLASS_TEXT) {
            when (variation) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> return FieldKind.PASSWORD
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> return FieldKind.USERNAME
            }
        }
        if (clazz == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) {
            return FieldKind.PASSWORD
        }

        // 4. Last resort: what the developer named the view or wrote in its hint.
        val nameLike = ((idEntry ?: "") + " " + (hintText ?: "")).lowercase()
        if (nameLike.isNotBlank()) {
            if (PASSWORD_WORDS.any { it in nameLike }) return FieldKind.PASSWORD
            if (USERNAME_WORDS.any { it in nameLike }) return FieldKind.USERNAME
        }
        return FieldKind.OTHER
    }
}
