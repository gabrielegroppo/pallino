@file:OptIn(ExperimentalJsExport::class)

import me.pallino.logic.sync.CloudLink

/** JS boundary of [CloudLink]: "off", "offline", "trouble" or "online". */
@JsExport
fun cloudLink(signedIn: Boolean, ended: Boolean, network: Boolean, failed: Boolean): String =
    CloudLink.of(signedIn, ended, network, failed).name.lowercase()
