// Copyright 2026, AsteriskBOX contributors
// SPDX-License-Identifier: GPL-3.0

package engine.singbox.config

import android.content.Context
import app.AppState
import engine.singbox.plugin.compilePluginOutbounds
import features.resources.runtime.skipsBundledCoreConfigCheck
import io.nekohasekai.libbox.checkConfig
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File

internal object SingBoxConfigChecker {
    fun check(root: JsonObject, encoded: String? = null) {
        SingBoxDeprecatedConfigValidator.validate(root)
        val compatibleRoot = root.withLibboxCompatibleXhttpUtls()
        checkConfig(if (encoded != null && compatibleRoot === root) encoded else encodeSingBoxJson(compatibleRoot))
    }
}

internal fun validateSingBoxRuntimeConfiguration(
    context: Context,
    state: AppState,
    customResourceFileOverrides: Map<Int, File> = emptyMap(),
) {
    // Check editable settings without the optional group hops. Runtime compilation uses the saved hops.
    val editableState = state.copy(
        outboundGroups = state.outboundGroups.map { group -> group.copy(detour = "", landing = "") },
    )
    val generated = SingBoxConfigCompiler.generate(
        context = context,
        appState = editableState,
        exposePorts = false,
        customResourceFileOverrides = customResourceFileOverrides,
    )
    if (context.skipsBundledCoreConfigCheck(state.runMode)) return
    // The core never sees plugin outbound types; check what it will run.
    val checked = compilePluginOutbounds(generated, state.pluginProtocols, target = null).root
    SingBoxConfigChecker.check(checked)
}

internal fun JsonObject.withLibboxCompatibleXhttpUtls(): JsonObject {
    val outbounds = this["outbounds"] as? JsonArray ?: return this
    var replaced = false
    val compatibleOutbounds = outbounds.map { element ->
        val outbound = element as? JsonObject ?: return@map element
        val sanitized = sanitizeOutboundXhttpUtls(outbound)
        if (sanitized !== outbound) {
            replaced = true
            sanitized
        } else {
            element
        }
    }
    if (!replaced) return this
    return JsonObject(
        buildMap {
            putAll(this@withLibboxCompatibleXhttpUtls)
            put("outbounds", JsonArray(compatibleOutbounds))
        },
    )
}

internal fun sanitizeOutboundXhttpUtls(outbound: JsonObject): JsonObject {
    val transport = outbound["transport"] as? JsonObject ?: return outbound
    val transportType = (transport["type"] as? JsonPrimitive)?.contentOrNull
    if (transportType != "xhttp") return outbound

    val tls = outbound["tls"] as? JsonObject ?: return outbound
    if (!tls.containsKey("utls")) return outbound

    val alpnArray = tls["alpn"] as? JsonArray
    val firstAlpn = (alpnArray?.firstOrNull() as? JsonPrimitive)?.contentOrNull
    if (firstAlpn != "h3") return outbound

    val updatedTls = JsonObject(tls.filterKeys { it != "utls" })
    return JsonObject(
        buildMap {
            putAll(outbound)
            put("tls", updatedTls)
        },
    )
}
