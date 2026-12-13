package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

import com.fivecord.App;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Takes saved accounts over from 5Cord X ("Move accounts" there). Only 5Cord itself can hand
 * them over: the caller has to be com.fivecord, signed with 12Cord's own key. You confirm first.
 */
public class ImportActivity extends Activity {
    static final String FIVECORD = "com.fivecord";

    /** Tests: the package that's allowed to call (the test runner, there). */
    public static volatile String allowedCallerForTests;
    public static volatile AlertDialog lastDialog;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String caller = getCallingPackage();
        if (!trusted(caller)) {
            Toast.makeText(this, "Accounts can only come from 5Cord.", Toast.LENGTH_LONG).show();
            setResult(RESULT_CANCELED);
            finish();
            return;
        }
        final JSONArray accounts = parse(getIntent().getStringExtra("accounts"));
        final String current = getIntent().getStringExtra("token");
        if (accounts.length() == 0 && current == null) {
            Toast.makeText(this, "5Cord has no accounts to move.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < accounts.length(); i++) {
            JSONObject a = accounts.optJSONObject(i);
            if (a == null) continue;
            String n = a.optString("global_name", "");
            names.append("\n• ").append(n.isEmpty() ? a.optString("username", "account") : n)
                    .append(" (@").append(a.optString("username", "?")).append(")");
        }
        lastDialog = new AlertDialog.Builder(this)
                .setTitle("Move accounts from 5Cord?")
                .setMessage("12Cord will log in with " + (accounts.length() == 1 ? "this account" : "these accounts")
                        + " from 5Cord, so you don't have to log in again:" + names
                        + "\n\nBoth apps stay logged in. Log out in either one whenever you like.")
                .setPositiveButton("Move accounts", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { take(accounts, current); }
                })
                .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { setResult(RESULT_CANCELED); finish(); }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface d) { setResult(RESULT_CANCELED); finish(); }
                })
                .show();
    }

    private boolean trusted(String caller) {
        String test = allowedCallerForTests; // tests start this without a result, so with no caller ("")
        if (test != null && test.equals(caller == null ? "" : caller)) return true;
        if (caller == null) return false;
        if (!FIVECORD.equals(caller)) return false;
        // same signing key as 12Cord
        return getPackageManager().checkSignatures(getPackageName(), caller) == PackageManager.SIGNATURE_MATCH;
    }

    private static JSONArray parse(String s) {
        try { return s == null ? new JSONArray() : new JSONArray(s); } catch (Exception e) { return new JSONArray(); }
    }

    private void take(JSONArray accounts, String current) {
        App app = App.get(this);
        JSONArray mine = app.prefs.accounts();
        JSONArray out = new JSONArray();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < mine.length(); i++) {
            JSONObject a = mine.optJSONObject(i);
            if (a == null) continue;
            out.put(a);
            ids.add(a.optString("id"));
        }
        int added = 0;
        for (int i = 0; i < accounts.length(); i++) {
            JSONObject a = accounts.optJSONObject(i);
            if (a == null || a.optString("token", "").isEmpty() || ids.contains(a.optString("id"))) continue;
            out.put(a);
            ids.add(a.optString("id"));
            added++;
        }
        app.prefs.setAccounts(out);
        String use = current != null ? current : out.length() > 0 ? out.optJSONObject(0).optString("token", null) : null;
        if (app.prefs.token() == null && use != null) app.login(use);
        Toast.makeText(this, added == 0 ? "Those accounts are already in 12Cord" : "Moved " + added + (added == 1 ? " account" : " accounts") + " from 5Cord",
                Toast.LENGTH_LONG).show();
        setResult(RESULT_OK);
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }
}
