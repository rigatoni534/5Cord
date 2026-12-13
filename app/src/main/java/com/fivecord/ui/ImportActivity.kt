@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fivecord.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fivecord.R
import com.fivecord.ui.kit.Avatar
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.positionOf
import com.fivecord.ui.kit.rememberEntrance
import com.fivecord.ui.kit.springIn
import org.json.JSONArray
import org.json.JSONObject

/**
 * Takes saved accounts over from 5Cord X ("Move accounts" there). Only 5Cord itself can hand
 * them over: the caller has to be com.fivecord, signed with 12Cord's own key. You confirm first.
 */
class ImportActivity : TwelveActivity() {

    private var accounts = JSONArray()
    private var current: String? = null

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        if (!trusted(callingPackage)) {
            Toast.makeText(this, "Accounts can only come from 5Cord.", Toast.LENGTH_LONG).show()
            setResult(Activity.RESULT_CANCELED)
            finish()
            return false
        }
        accounts = parse(intent.getStringExtra("accounts"))
        current = intent.getStringExtra("token")
        if (accounts.length() == 0 && current == null) {
            Toast.makeText(this, "5Cord has no accounts to move.", Toast.LENGTH_LONG).show()
            finish()
            return false
        }
        setResult(Activity.RESULT_CANCELED)
        lastCreated = this
        return true
    }

    @Composable
    override fun Content() {
        val scheme = MaterialTheme.colorScheme
        val list = (0 until accounts.length()).mapNotNull { accounts.optJSONObject(it) }
        val entrance = rememberEntrance()
        Surface(color = scheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(32.dp))
                // 5 → 12: the old app's mark handing over to the new one
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.springIn(entrance, 0)) {
                    Box(Modifier.size(72.dp).clip(MaterialShapes.Circle.toShape()).background(scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center) {
                        Text("5", style = MaterialTheme.typography.headlineMediumEmphasized, color = scheme.onSurfaceVariant)
                    }
                    Sym(R.drawable.mi_arrow_forward, tint = scheme.primary, modifier = Modifier.padding(horizontal = 12.dp))
                    Box(Modifier.size(96.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center) {
                        Text("12", style = MaterialTheme.typography.headlineLargeEmphasized, color = scheme.onPrimaryContainer)
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text("Move accounts from 5Cord?", style = MaterialTheme.typography.headlineMediumEmphasized,
                    textAlign = TextAlign.Center, modifier = Modifier.springIn(entrance, 1).testTag("import_title"))
                Spacer(Modifier.height(8.dp))
                Text(
                    "12Cord will log in with " + (if (list.size == 1) "this account" else "these accounts") +
                        " from 5Cord, so you don't have to log in again.",
                    style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.springIn(entrance, 2),
                )
                Spacer(Modifier.height(24.dp))
                Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                    list.forEachIndexed { i, a ->
                        val id = a.optString("id")
                        val avatar = a.optString("avatar", "").takeIf { it.isNotEmpty() }
                            ?.let { "https://cdn.discordapp.com/avatars/$id/$it.png?size=128" }
                        val name = a.optString("global_name", "").ifEmpty { a.optString("username", "account") }
                        Group(positionOf(i, list.size), color = scheme.surfaceContainer,
                            modifier = Modifier.springIn(entrance, 3 + i).testTag("import_account_$i")) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(avatar, size = 44.dp, fallback = name)
                                Spacer(Modifier.size(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("@" + a.optString("username", "?"), style = MaterialTheme.typography.bodyMedium,
                                        color = scheme.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Both apps stay logged in. Log out in either one whenever you like.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(28.dp))
                Button(
                    onClick = { take() }, shapes = ButtonDefaults.shapes(),
                    contentPadding = ButtonDefaults.MediumContentPadding,
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().height(ButtonDefaults.MediumContainerHeight).testTag("import_move"),
                ) { Text("Move accounts", style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight)) }
                TextButton(onClick = { finish() }, modifier = Modifier.padding(top = 4.dp).testTag("import_cancel")) { Text("Cancel") }
            }
        }
    }

    private fun trusted(caller: String?): Boolean {
        val test = allowedCallerForTests // tests start this without a result, so with no caller ("")
        if (test != null && test == (caller ?: "")) return true
        if (caller == null || caller != FIVECORD) return false
        // same signing key as 12Cord
        return packageManager.checkSignatures(packageName, caller) == PackageManager.SIGNATURE_MATCH
    }

    /** Adds the accounts 12Cord doesn't have yet, logs in if needed, and opens the main screen. */
    fun take() {
        val mine = app.prefs.accounts()
        val out = JSONArray()
        val ids = HashSet<String>()
        for (i in 0 until mine.length()) {
            val a = mine.optJSONObject(i) ?: continue
            out.put(a)
            ids.add(a.optString("id"))
        }
        var added = 0
        for (i in 0 until accounts.length()) {
            val a = accounts.optJSONObject(i) ?: continue
            if (a.optString("token", "").isEmpty() || a.optString("id") in ids) continue
            out.put(a)
            ids.add(a.optString("id"))
            added++
        }
        app.prefs.setAccounts(out)
        val use = current ?: if (out.length() > 0) out.optJSONObject(0).optString("token", null) else null
        if (app.prefs.token() == null && use != null) app.login(use)
        Toast.makeText(this,
            if (added == 0) "Those accounts are already in 12Cord" else "Moved $added " + (if (added == 1) "account" else "accounts") + " from 5Cord",
            Toast.LENGTH_LONG).show()
        setResult(Activity.RESULT_OK)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        const val FIVECORD = "com.fivecord"

        /** Tests: the package that's allowed to call (the test runner, there). */
        @JvmField @Volatile var allowedCallerForTests: String? = null
        /** Tests: the screen that's showing. */
        @JvmField @Volatile var lastCreated: ImportActivity? = null

        private fun parse(s: String?): JSONArray = try { if (s == null) JSONArray() else JSONArray(s) } catch (_: Exception) { JSONArray() }
    }
}
