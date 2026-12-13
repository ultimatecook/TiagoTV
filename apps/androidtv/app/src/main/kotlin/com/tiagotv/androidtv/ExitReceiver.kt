package com.tiagotv.androidtv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Turns the NordVPN exit (NordExit) on or off from a computer:
 *
 *     adb shell am broadcast -n com.tiagotv.androidtv/.ExitReceiver -a com.tiagotv.androidtv.NORD \
 *         --es user <service user> --es pass <service password> [--es host esNNN.nordvpn.com]
 *
 * Without a user and a password it turns it off. Only the shell (adb) and
 * the system may send it: the manifest asks for DUMP, which apps cannot
 * hold. The answer says what is on, never the credentials.
 */
class ExitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val user = intent.getStringExtra("user")?.trim().orEmpty()
        val pass = intent.getStringExtra("pass")?.trim().orEmpty()
        val host = intent.getStringExtra("host")?.trim()?.lowercase()
        if (user.isEmpty() || pass.isEmpty()) {
            NordExit.clear(context)
        } else {
            NordExit.save(context, NordAccount(user, pass), host?.takeIf(NordExit::validHost))
        }
        NordExit.apply(context)
        setResult(Activity.RESULT_OK, NordExit.describe(context), null)
    }

    companion object {
        const val ACTION = "com.tiagotv.androidtv.NORD"
    }
}
