package org.cy.qna

import org.jetbrains.compose.resources.StringResource

internal class UserError(
    val resource: StringResource,
    vararg val args: Any,
) : IllegalArgumentException()
