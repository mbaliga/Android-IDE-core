package dev.fonebrew.domain.layout

/**
 * Which row density a [ScreenClass] gets. Pure and Compose-free so the rule is JVM-tested.
 *
 * POINTER (compact, mouse-sized rows) only for a docked desktop-class window: [ScreenClass.DESKTOP]
 * and [ScreenClass.ULTRAWIDE], which [ScreenClassResolver] only returns in a desktop context
 * (external display, or keyboard AND pointer together). PHONE and TABLET stay TOUCH, so the 48 dp
 * target rule holds on every handheld window. Opt-in only; never the default.
 */
fun usesPointerDensity(screenClass: ScreenClass): Boolean =
    screenClass == ScreenClass.DESKTOP || screenClass == ScreenClass.ULTRAWIDE
