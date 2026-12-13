package com.fivecord.ui;

import com.fivecord.ui.kit.M3Dialog;
import android.content.DialogInterface;
import android.os.Bundle;

import com.fivecord.Bookmarks;
import com.fivecord.model.Message;

/** 5Cord bookmarks: messages saved on this phone. Long-press to remove one. */
public final class BookmarksActivity extends MessageListActivity {
    private Bookmarks bookmarks;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getActionBar().setTitle("Bookmarks");
        getActionBar().setSubtitle("Saved on this phone");
        bookmarks = new Bookmarks(this);
    }

    @Override protected void onResume() {
        super.onResume();
        show(bookmarks.list(), "No bookmarks yet.\nLong-press a message and pick \"Bookmark\" to keep it here.");
    }

    @Override protected void onLongPress(final Message m) {
        new M3Dialog.Builder(this).setTitle("Remove bookmark?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        bookmarks.toggle(m);
                        show(bookmarks.list(), "No bookmarks yet.\nLong-press a message and pick \"Bookmark\" to keep it here.");
                    }
                }).show();
    }
}
