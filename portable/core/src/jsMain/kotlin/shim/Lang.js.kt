// SPDX-License-Identifier: GPL-3.0-or-later
// What Kotlin for iPhone brings itself, under the same names, and Kotlin for Node does not.
@file:Suppress("unused", "PackageDirectoryMismatch", "EXTENSION_SHADOWED_BY_MEMBER")

package kotlin

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER, AnnotationTarget.CONSTRUCTOR)
annotation class Throws(vararg val exceptionClasses: kotlin.reflect.KClass<out Throwable>)

class OutOfMemoryError(message: String? = null) : VirtualMachineError(message)
