// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.domain.cloud

import org.json.JSONObject

/**
 * The words under [key], or none. On a phone `optString` turns a JSON null into the four letters "null", which
 * the JVM's own org.json doesn't, so no test on a computer sees it; and some services stream `"content":null`
 * for as long as a model thinks. Whatever comes from a provider is read with this.
 */
internal fun JSONObject.words(key: String, otherwise: String = ""): String = if (isNull(key)) otherwise else optString(key, otherwise)
