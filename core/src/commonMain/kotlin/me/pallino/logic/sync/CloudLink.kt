package me.pallino.logic.sync

/** How Pallino Cloud is doing, in the one word the ring around the user's picture says with its colour. */
enum class CloudLink {
    /** No account here: no ring. */
    Off,

    /** No network here: what changes goes when it is back. */
    Offline,

    /** There is a network, yet nothing is kept in step: the server doesn't answer or refuses, or the session has ended. */
    Trouble,
    Online;

    companion object {
        /**
         * [signedIn]: there is an account here, also one whose session [ended]; [network]: this device has one; [failed]: the
         * last sync did. Without a network nothing is known of the server, whatever the last sync said.
         */
        fun of(signedIn: Boolean, ended: Boolean, network: Boolean, failed: Boolean): CloudLink = when {
            !signedIn -> Off
            !network -> Offline
            ended || failed -> Trouble
            else -> Online
        }
    }
}
