package com.example.app.screens

import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import kotlin.test.BeforeTest

/**
 * Pins the language for the tests of the decision blocks (question form, approval, proposal,
 * "action required").
 *
 * It has to be *pinned* and not merely defaulted: without this the app resolves its language from
 * the machine's own locale, and the same test would pass on a developer's laptop and fail on a CI
 * runner whose JVM reports `en_US`. A class to extend rather than a function to remember to call,
 * for the same reason. Test source sets are not shared between modules, hence this copy of
 * `:shared`'s `RussianUiTest`.
 */
abstract class RussianDecisionTest {

    @BeforeTest
    fun pinLanguage() = AppLocale.useForTesting(Lang.Ru)
}
