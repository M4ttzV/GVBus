package org.gvbus

import android.content.Context
import org.json.JSONObject

object UserAgent {

    private var cachedUserAgent: String? = null

    fun get(context: Context): String {
        cachedUserAgent?.let { return it }

        val raw = context.assets.open("UserAgent.json").bufferedReader().use { it.readText() }
        val loaded = JSONObject(raw).getString("user_agent").trim()
        cachedUserAgent = loaded
        return loaded
    }
}