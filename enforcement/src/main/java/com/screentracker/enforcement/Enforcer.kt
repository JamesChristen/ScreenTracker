package com.screentracker.enforcement

import android.content.Context

/**
 * Something that can stop an app from being used once its limit is reached.
 * v1: [AccessibilityEnforcer]. Later: a Device Owner version that suspends packages
 * (greyed-out icon, like Digital Wellbeing), mainly for a child's phone.
 */
interface Enforcer {
    val name: String
    /** True when this enforcer is set up and able to block apps. */
    fun isActive(context: Context): Boolean
}
