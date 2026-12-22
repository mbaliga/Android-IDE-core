package dev.fonebrew.portable
actual fun pauseFor(ms: Long) = platform.Foundation.NSThread.sleepForTimeInterval(ms / 1000.0)
