// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#define ANDROID_LOG_ERROR 6
#define ANDROID_LOG_INFO 4
// Nothing is logged on iPhone: a path can name a chat.
#define __android_log_print(level, tag, ...) ((void)0)
