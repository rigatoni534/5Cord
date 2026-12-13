package com.fivecord;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.test.InstrumentationTestCase;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.text.style.URLSpan;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.ImageView;
import android.widget.ListView;

import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.Overwrite;
import com.fivecord.model.Role;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.Http;
import com.fivecord.ui.CallActivity;
import com.fivecord.ui.ChatActivity;
import com.fivecord.ui.ImageActivity;
import com.fivecord.ui.MainActivity;
import com.fivecord.ui.MediaActivity;
import com.fivecord.ui.SettingsActivity;
import com.fivecord.util.Markdown;
import com.fivecord.util.Perms;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Drives the real UI against a local mock of Discord's REST API and a Store
 * filled with fake READY data, saving screenshots to files/shots/.
 * Run: ./gradlew connectedDebugAndroidTest (emulator/device on adb).
 */
public class ScreensTest extends InstrumentationTestCase {
    static final String ME = "100000000000000001", ALICE = "100000000000000002", BOB = "100000000000000003";
    static final String CAROL = "100000000000000077", DAVE = "100000000000000078", EVE = "100000000000000079";
    static final String GUILD = "200000000000000001", ROLE_MOD = "200000000000000099";
    static final String PEPE = "600000000000000001", RICH = "400000000000000051";
    static final String CAT = "300000000000000001", GENERAL = "300000000000000002", NEWS = "300000000000000003",
            SECRET = "300000000000000004", RANDOM = "300000000000000005", DM = "300000000000000010",
            FORUM = "300000000000000006", THREAD = "300000000000000030", NEW_POST = "300000000000000031";

    private Mock server;
    private App app;
    private Instrumentation inst;
    private File shots;

    @Override protected void setUp() throws Exception {
        super.setUp();
        inst = getInstrumentation();
        app = (App) inst.getTargetContext().getApplicationContext();
        App.gatewayDisabledForTests = true;
        // the emulator may push a system HTTP proxy; the mock lives on loopback
        System.setProperty("http.nonProxyHosts", "127.0.0.1|localhost");
        Http.allowCleartextForTests = true;
        server = new Mock();
        InputStream og = inst.getContext().getAssets().open("voice.ogg");
        ByteArrayOutputStream ob = new ByteArrayOutputStream();
        byte[] obuf = new byte[8192];
        for (int n; (n = og.read(obuf)) > 0; ) ob.write(obuf, 0, n);
        og.close();
        server.ogg = ob.toByteArray();
        server.mp4 = asset("video.mp4");
        server.start();
        Api.testBaseUrl = "http://127.0.0.1:" + server.port + "/api/v9";
        User.cdn = "http://127.0.0.1:" + server.port;
        shots = new File(app.getFilesDir(), "shots");
        shots.mkdirs();
        app.prefs.setFloatShot(false); // only testFloatingShot wants the floating button
        com.fivecord.util.Palette.set(app, "discord_dark");
    }

    @Override protected void tearDown() throws Exception {
        server.stop();
        User.cdn = "https://cdn.discordapp.com";
        super.tearDown();
    }

    public void testMockReachable() throws Exception {
        android.util.Log.i("5Cord/Mock", "direct call start " + Api.testBaseUrl);
        String r = app.api.execute("GET", "/channels/" + GENERAL + "/messages?limit=50", null, "x");
        android.util.Log.i("5Cord/Mock", "direct call ok " + r.length());
        assertTrue(r.startsWith("["));
    }

    // ---- markdown ---------------------------------------------------------------

    public void testMarkdown() throws Exception {
        inst.runOnMainSync(new Runnable() { @Override public void run() { app.store.applyReady(ready()); } });
        Markdown md = new Markdown(app, app.store);
        for (String s : samples()) {
            Message m = new Message();
            m.content = s;
            m.guildId = GUILD;
            CharSequence out = md.render(m);
            assertNotNull(out);
        }
        Message m = new Message();
        m.content = "**bold** see https://example.com/x.";
        Spanned sp = (Spanned) md.render(m);
        assertEquals("bold see https://example.com/x.", sp.toString());
        assertEquals(1, sp.getSpans(0, sp.length(), StyleSpan.class).length);
        URLSpan[] urls = sp.getSpans(0, sp.length(), URLSpan.class);
        assertEquals(1, urls.length);
        assertEquals("https://example.com/x", urls[0].getURL()); // trailing dot not part of link
        m.content = "snake_case_name stays plain";
        assertEquals("snake_case_name stays plain", md.render(m).toString());
        m.content = "unclosed **bold and `code";
        assertEquals("unclosed **bold and `code", md.render(m).toString());
    }

    // ---- screens -----------------------------------------------------------------

    public void testScreens() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setLastGuild(GUILD);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});

        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setClassName(app.getPackageName(), MainActivity.class.getName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity main = inst.startActivitySync(i);
        settle(3000);
        shot(main, "1_guild_channels");
        // hidden channel must not be listed
        ListView channels = (ListView) main.findViewById(R.id.channels);
        for (int p = 0; p < channels.getCount(); p++) {
            Channel c = (Channel) channels.getItemAtPosition(p);
            assertFalse("secret channel visible", SECRET.equals(c.id));
        }
        final ListView guilds = (ListView) main.findViewById(R.id.guilds);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            guilds.performItemClick(guilds.getChildAt(0), 0, 0);
        }});
        settle(1500);
        shot(main, "2_dms");

        Activity chat = inst.startActivitySync(ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return server.hits.get() >= 1; } }, 120000);
        settle(6000);
        shot(chat, "3_chat");
        final ListView msgList = (ListView) chat.findViewById(R.id.messages);
        inst.runOnMainSync(new Runnable() { @Override public void run() { msgList.setSelectionFromTop(29, 0); } });
        settle(2000);
        shot(chat, "3b_markdown");
        inst.runOnMainSync(new Runnable() { @Override public void run() { msgList.setSelectionFromTop(36, 0); } });
        settle(3000);
        shot(chat, "3c_reply_image");
        // long-press a message: Material bottom sheet with icons
        com.fivecord.ui.BottomSheet.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            for (int i = 0; i < msgList.getChildCount(); i++) {
                View row = msgList.getChildAt(i);
                if (row.getTag() instanceof com.fivecord.model.Message) { row.performLongClick(); return; }
            }
        }});
        settle(1500);
        android.app.Dialog sheetDlg = com.fivecord.ui.BottomSheet.lastShown;
        assertNotNull(sheetDlg);
        shotView(sheetDlg.getWindow().getDecorView(), "3d_message_sheet");
        final android.app.Dialog sd = sheetDlg;
        inst.runOnMainSync(new Runnable() { @Override public void run() { sd.dismiss(); } });
        settle(500);

        // scroll to top -> older page via ?before=
        final ListView list = (ListView) chat.findViewById(R.id.messages);
        inst.runOnMainSync(new Runnable() { @Override public void run() { list.setSelection(0); } });
        waitFor(new Check() { @Override public boolean ok() { return server.olderRequested; } }, 120000);
        settle(4000);
        shot(chat, "4_chat_older");
        inst.runOnMainSync(new Runnable() { @Override public void run() { list.setSelection(list.getCount() - 1); } });
        settle(1500);

        // send a message
        final EditText input = (EditText) chat.findViewById(R.id.input);
        final View send = chat.findViewById(R.id.send);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            input.setText("Hello from **5Cord** on Android 5!");
            send.performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return server.posted != null; } }, 120000);
        settle(3000);
        assertTrue(server.posted.contains("Hello from"));
        // simulate an incoming gateway message that mentions me
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            try {
                app.store.messageCreate(Message.parse(msg("400000000000009999", BOB, "hey <@" + ME + "> are you there?", null)));
            } catch (Exception e) { throw new RuntimeException(e); }
        }});
        settle(2500);
        shot(chat, "5_chat_sent_and_mention");

        Activity settings = inst.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(2500);
        shot(settings, "6_settings");

        Intent img = new Intent(app, ImageActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        img.putExtra("url", "http://127.0.0.1:" + server.port + "/img.png?width=600&height=400");
        img.putExtra("original", "http://127.0.0.1:" + server.port + "/img.png");
        img.putExtra("name", "img.png");
        Activity image = inst.startActivitySync(img);
        settle(4000);
        shot(image, "7_image");
        assertTrue("ack sent", server.acked);
    }

    // ---- embeds, GIFs, emoji, stickers, reactions ------------------------------------

    public void testRichContent() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return server.hits.get() >= 1; } }, 120000);
        settle(3000);
        final ListView list = (ListView) chat.findViewById(R.id.messages);
        final int[] richPos = {-1};
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            for (int i = 0; i < list.getCount(); i++) {
                Object o = list.getItemAtPosition(i);
                if (o instanceof Message && RICH.equals(((Message) o).id)) richPos[0] = i;
            }
            list.setSelectionFromTop(richPos[0], 0);
        }});
        assertTrue("rich message loaded", richPos[0] > 0);
        settle(4000);
        shot(chat, "12_embed_reactions");
        // the GIF link text is hidden, only the picture remains
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            Message gif = (Message) list.getItemAtPosition(richPos[0] + 1);
            assertEquals("", gif.content);
            assertEquals(1, gif.attachments.size());
            assertTrue(gif.attachments.get(0).isGifv());
            list.setSelectionFromTop(richPos[0] + 1, 0);
        }});
        settle(4000);
        shot(chat, "13_gif_emoji_sticker");
        assertTrue("custom emoji/sticker images requested", server.emojiHits.get() >= 2);

        // tap 👍 (mine) -> DELETE, tap again -> PUT
        inst.runOnMainSync(new Runnable() { @Override public void run() { list.setSelectionFromTop(richPos[0], 0); } });
        settle(2500);
        final View[] chip = new View[1];
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            for (int i = 0; i < list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                if (row.getTag() instanceof Message && RICH.equals(((Message) row.getTag()).id)) {
                    chip[0] = ((android.view.ViewGroup) row.findViewById(R.id.reactions)).getChildAt(0);
                }
            }
            chip[0].performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return server.reactionCalls.size() >= 1; } }, 60000);
        assertTrue(server.reactionCalls.get(0), server.reactionCalls.get(0).startsWith("DELETE ") && server.reactionCalls.get(0).endsWith("/reactions/%F0%9F%91%8D/@me"));
        settle(1500);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            for (int i = 0; i < list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                if (row.getTag() instanceof Message && RICH.equals(((Message) row.getTag()).id))
                    ((android.view.ViewGroup) row.findViewById(R.id.reactions)).getChildAt(0).performClick();
            }
        }});
        waitFor(new Check() { @Override public boolean ok() { return server.reactionCalls.size() >= 2; } }, 60000);
        assertTrue(server.reactionCalls.get(1), server.reactionCalls.get(1).startsWith("PUT "));

        // emoji picker: custom server emoji tab is there; pick one into the message box
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.util.EmojiData.peek() != null; } }, 60000);
        com.fivecord.ui.EmojiPicker.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.findViewById(R.id.emoji).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() {
            com.fivecord.ui.EmojiPicker p = com.fivecord.ui.EmojiPicker.lastShown;
            return p != null && p.itemCount() > 0;
        }}, 60000);
        settle(3000);
        final com.fivecord.ui.EmojiPicker picker = com.fivecord.ui.EmojiPicker.lastShown;
        shotView(picker.dialog().getWindow().getDecorView(), "14_emoji_picker");
        inst.runOnMainSync(new Runnable() { @Override public void run() { picker.pickForTests(0); } });
        settle(1000);
        final EditText input = (EditText) chat.findViewById(R.id.input);
        assertTrue("emoji inserted", input.length() > 0);
        // typed :aliases: are converted on send
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            input.setText("gg :pepe: :thumbsup:");
            chat.findViewById(R.id.send).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return server.posted != null; } }, 60000);
        JSONObject sent = new JSONObject(server.posted);
        assertEquals("gg <:pepe:" + PEPE + "> \uD83D\uDC4D", sent.getString("content"));
        settle(1500);
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });
        settle(1500);
    }

    // ---- member lists, group DM collage, profiles ----------------------------------------

    // ---- typing, autocomplete, pins, search, jump, share -----------------------------

    public void testChatTools() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setDmAvatars(true);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
            List<Store.ListOp> ops = new ArrayList<>();
            Store.ListOp sync = new Store.ListOp();
            sync.op = "SYNC";
            sync.start = 0;
            sync.end = 99;
            sync.items = new ArrayList<>();
            sync.items.add(group("online", 3));
            sync.items.add(member(ALICE, "alice", "Alice", "Alice (mod)", ROLE_MOD, "online", null));
            sync.items.add(member(BOB, "bob", null, null, null, "online", null));
            sync.items.add(member("100000000000000004", "alfred", "Alfred", null, null, "online", null));
            ops.add(sync);
            app.store.memberListUpdate(GUILD, "everyone", 3, 3, ops);
        }});
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return server.hits.get() >= 1; } }, 120000);
        settle(3000);

        // someone else typing
        final View typing = chat.findViewById(R.id.typing);
        final TextView typingText = (TextView) chat.findViewById(R.id.typing_text);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.typingStart(GENERAL, BOB, "bob");
            app.store.typingStart(GENERAL, ALICE, "Alice (mod)");
        }});
        settle(500);
        assertEquals(View.VISIBLE, typing.getVisibility());
        assertEquals("bob and Alice (mod) are typing…", typingText.getText().toString());

        // me typing: one POST /typing, then autocomplete for @al
        final EditText input = (EditText) chat.findViewById(R.id.input);
        final ListView auto = (ListView) chat.findViewById(R.id.autocomplete);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            input.requestFocus();
            input.setText("hey @al");
            input.setSelection(input.length());
        }});
        waitFor(new Check() { @Override public boolean ok() { return server.typingHits.get() == 1; } }, 20000);
        settle(800);
        assertEquals(View.VISIBLE, auto.getVisibility());
        assertTrue("suggestions: " + auto.getCount(), auto.getCount() >= 2); // Alice (mod), Alfred
        shot(chat, "19_typing_autocomplete");
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            auto.performItemClick(auto.getChildAt(0), 0, 0);
        }});
        settle(300);
        assertEquals("hey @Alice (mod) ", input.getText().toString());
        assertEquals(View.GONE, auto.getVisibility());
        // :pe → custom emoji
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            input.append(":pe");
        }});
        settle(800);
        assertEquals(View.VISIBLE, auto.getVisibility());
        inst.runOnMainSync(new Runnable() { @Override public void run() { auto.performItemClick(auto.getChildAt(0), 0, 0); } });
        settle(300);
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.findViewById(R.id.send).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.posted != null; } }, 30000);
        assertTrue(server.posted, server.posted.contains("hey <@" + ALICE + "> <:pepe:" + PEPE + ">"));
        assertEquals(1, server.typingHits.get()); // no second typing call within 8 s

        // pins
        Intent pi = new Intent(app, com.fivecord.ui.SearchActivity.class).putExtra("channel_id", GENERAL)
                .putExtra("guild_id", GUILD).putExtra("pins", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity pins = inst.startActivitySync(pi);
        final ListView pinList = findList(pins);
        waitFor(new Check() { @Override public boolean ok() { return pinList.getCount() == 1; } }, 30000);
        settle(1500);
        shot(pins, "20_pins");
        inst.runOnMainSync(new Runnable() { @Override public void run() { pins.finish(); } });

        // search: the first answer is "still indexing", the client retries
        Intent si = new Intent(app, com.fivecord.ui.SearchActivity.class).putExtra("channel_id", GENERAL)
                .putExtra("guild_id", GUILD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity search = inst.startActivitySync(si);
        final EditText q = (EditText) search.findViewById(R.id.search_query);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            q.setText("S4");
            q.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        }});
        final ListView results = findList(search);
        waitFor(new Check() { @Override public boolean ok() { return results.getCount() == 2; } }, 30000);
        assertEquals(2, server.searchHits.get());
        assertTrue(server.lastSearch, server.lastSearch.contains("/guilds/" + GUILD + "/messages/search?content=S4&channel_id=" + GENERAL));
        settle(1500);
        shot(search, "21_search");
        inst.runOnMainSync(new Runnable() { @Override public void run() { search.finish(); } });

        // jump to an old message that isn't loaded
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.jumpTo("400000000000000003"); } });
        waitFor(new Check() { @Override public boolean ok() { return server.aroundRequested; } }, 30000);
        settle(2000);
        assertEquals(View.VISIBLE, chat.findViewById(R.id.jump_present).getVisibility());
        shot(chat, "22_jumped");
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });

        // share sheet: text + a picture → pick the DM → chat opens with both, nothing sent
        File dir = com.fivecord.util.CameraProvider.dir(app);
        File photo = new File(dir, "photo_123.jpg");
        Bitmap bm = Bitmap.createBitmap(300, 200, Bitmap.Config.RGB_565);
        new Canvas(bm).drawColor(Color.rgb(230, 126, 34));
        FileOutputStream fo = new FileOutputStream(photo);
        bm.compress(Bitmap.CompressFormat.JPEG, 90, fo);
        fo.close();
        Intent share = new Intent(Intent.ACTION_SEND).setType("image/jpeg")
                .putExtra(Intent.EXTRA_TEXT, "look at this")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://com.fivecord.camera/photo_123.jpg"))
                .setClassName(app.getPackageName(), "com.fivecord.ui.ShareActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity sheet = inst.startActivitySync(share);
        final ListView targets = findList(sheet);
        settle(1500);
        shot(sheet, "23_share_sheet");
        int dmRow = -1;
        for (int k = 0; k < targets.getCount(); k++) {
            if (((com.fivecord.model.Channel) targets.getItemAtPosition(k)).id.equals(DM)) dmRow = k;
        }
        assertTrue("DM listed", dmRow >= 0);
        final int row = dmRow;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            targets.performItemClick(targets.getChildAt(row - targets.getFirstVisiblePosition()), row, 0);
        }});
        waitFor(new Check() { @Override public boolean ok() {
            ChatActivity c = ChatActivity.lastCreated;
            return c != null && DM.equals(c.channelId());
        }}, 20000);
        final ChatActivity shared = ChatActivity.lastCreated;
        waitFor(new Check() { @Override public boolean ok() { return shared.pendingCount() == 1; } }, 30000);
        assertEquals("look at this", ((EditText) shared.findViewById(R.id.input)).getText().toString());
        settle(2000);
        shot(shared, "24_shared_into_chat");
        inst.runOnMainSync(new Runnable() { @Override public void run() { shared.finish(); } });
    }

    // ---- v3 ----------------------------------------------------------------------------

    /** 3.3: folders, voice channels, bot components, modals, slash commands, GIFs, voice messages, drafts, slowmode, blocked. */
    public void testParity33() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setDraft(GENERAL, null);
        app.prefs.setOpenFolders(new java.util.HashSet<String>());
        server.parityPage = true;
        final Store.ReadyData r = ready();
        Store.Folder f = new Store.Folder();
        f.id = "5"; f.name = "Phones"; f.color = 0xFFE67E22;
        f.guildIds.add(GUILD); f.guildIds.add("200000000000000002");
        r.folders.add(f);
        Guild g = r.guilds.get(0);
        Channel voice = ch("300000000000000040", Channel.GUILD_VOICE, "Hangout", 5, CAT);
        g.channels.add(voice);
        Guild.Voice v1 = new Guild.Voice(); v1.userId = ALICE; v1.channelId = voice.id; v1.mute = true;
        v1.user = new User(); v1.user.id = ALICE; v1.user.username = "alice"; v1.user.globalName = "Alice";
        g.voice.put(ALICE, v1);
        for (Channel c : g.channels) if (c.id.equals(GENERAL)) c.slowmode = 30;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(r);
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});

        // server folder, closed then open; voice channel with who's in it
        final MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class)
                .putExtra(MainActivity.EXTRA_GUILD, GUILD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(2000);
        final View mainRoot = main.getWindow().getDecorView();
        final View folder = mainRoot.findViewWithTag("folder_5");
        assertNotNull("folder row", folder);
        assertNull("closed folder hides its servers", mainRoot.findViewWithTag("guild_" + GUILD));
        assertNotNull("voice user", mainRoot.findViewWithTag("voice_user_" + ALICE));
        assertNotNull(findText(mainRoot, "Hangout"));
        shot(main, "80_folder_closed_voice");
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            ListView gl = (ListView) main.findViewById(R.id.guilds);
            int pos = gl.getPositionForView(folder);
            gl.performItemClick(folder, pos, pos);
        }});
        settle(1500);
        assertNotNull("open folder shows its servers", mainRoot.findViewWithTag("guild_" + GUILD));
        shot(main, "81_folder_open");
        inst.runOnMainSync(new Runnable() { @Override public void run() { main.finish(); } });

        // chat with bot components
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final View root = chat.getWindow().getDecorView();
        waitFor(new Check() { @Override public boolean ok() {
            for (Message m : chat.loadedMessages()) if ("400000000000000052".equals(m.id)) return true;
            return false;
        }}, 60000);
        settle(1500);
        final ListView list = (ListView) chat.findViewById(R.id.messages);
        scrollTo(chat, list, "400000000000000052");
        assertNotNull("bot button", root.findViewWithTag("button_roll"));
        shot(chat, "82_bot_buttons");
        inst.runOnMainSync(new Runnable() { @Override public void run() { root.findViewWithTag("button_roll").performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"custom_id\":\"roll\"") != null; } }, 20000);
        String ia = server.interaction("\"custom_id\":\"roll\"");
        assertTrue(ia, ia.contains("\"type\":3") && ia.contains("\"application_id\":\"700000000000000001\"") && ia.contains("\"session_id\""));
        // select menu → dialog → pick the second option
        inst.runOnMainSync(new Runnable() { @Override public void run() { root.findViewWithTag("select_size").performClick(); } });
        settle(1000);
        final android.app.AlertDialog sel = com.fivecord.ui.Components.lastDialog;
        assertNotNull(sel);
        shotView(sel.getWindow().getDecorView(), "83_select_menu");
        inst.runOnMainSync(new Runnable() { @Override public void run() { sel.getListView().performItemClick(null, 1, 1); } });
        waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"values\":[\"m\"]") != null; } }, 20000);
        // the bot answers with a form (modal)
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            try {
                JSONObject d = new JSONObject("{\"id\":\"900000000000000001\",\"nonce\":\"1\",\"channel_id\":\"" + GENERAL + "\",\"title\":\"Feedback\",\"custom_id\":\"fb\","
                        + "\"application\":{\"id\":\"700000000000000001\"},\"components\":[{\"type\":1,\"components\":[{\"type\":4,\"custom_id\":\"name\",\"label\":\"Your name\",\"style\":1,\"required\":true}]},"
                        + "{\"type\":18,\"label\":\"Thoughts\",\"component\":{\"type\":4,\"custom_id\":\"text\",\"style\":2,\"required\":false}}]}");
                app.store.interaction("INTERACTION_MODAL_CREATE", d);
            } catch (Exception e) { throw new RuntimeException(e); }
        }});
        settle(1000);
        final android.app.AlertDialog modal = com.fivecord.ui.Components.lastDialog;
        assertNotSame(sel, modal);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            ((EditText) modal.getWindow().getDecorView().findViewWithTag("modal_name")).setText("Sam");
        }});
        settle(500);
        shotView(modal.getWindow().getDecorView(), "84_modal");
        inst.runOnMainSync(new Runnable() { @Override public void run() { modal.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"value\":\"Sam\"") != null; } }, 20000);
        assertTrue(server.interaction("\"value\":\"Sam\"").contains("\"type\":5"));

        // Components V2, ephemeral note, blocked messages, subtext
        scrollTo(chat, list, "400000000000000055");
        assertNotNull("V2 text", findTextContaining(root, "Server stats"));
        shot(chat, "85_components_v2");
        scrollTo(chat, list, "400000000000000058");
        assertNotNull("ephemeral", root.findViewWithTag("dismiss_400000000000000056"));
        View blocked = root.findViewWithTag("blocked_400000000000000057");
        assertNotNull("blocked notice", blocked);
        assertTrue(((TextView) blocked).getText().toString().contains("2 blocked messages"));
        shot(chat, "86_ephemeral_blocked");

        // voice message plays (Ogg Opus through MediaCodec)
        scrollTo(chat, list, "400000000000000060");
        final View play = root.findViewWithTag("audio_play");
        assertNotNull("voice message", play);
        com.fivecord.ui.AudioPlayer.testPosMs = 0;
        com.fivecord.ui.AudioPlayer.testFail = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { play.performClick(); } });
        waitFor(new Check() { @Override public boolean ok() {
            return com.fivecord.ui.AudioPlayer.testPosMs > 500 || com.fivecord.ui.AudioPlayer.testFail != null; } }, 30000);
        assertNull("audio: " + com.fivecord.ui.AudioPlayer.testFail, com.fivecord.ui.AudioPlayer.testFail);
        shot(chat, "87_voice_message");
        inst.runOnMainSync(new Runnable() { @Override public void run() { play.performClick(); } }); // pause

        // slash command: "/" lists the server's commands; the form sends an interaction
        final EditText input = (EditText) chat.findViewById(R.id.input);
        inst.runOnMainSync(new Runnable() { @Override public void run() { input.requestFocus(); input.setText("/ro"); input.setSelection(3); } });
        final ListView ac = (ListView) chat.findViewById(R.id.autocomplete);
        waitFor(new Check() { @Override public boolean ok() { return ac.getVisibility() == View.VISIBLE && findText(ac, "roll") != null; } }, 20000);
        shot(chat, "88_slash_autocomplete");
        inst.runOnMainSync(new Runnable() { @Override public void run() { ac.performItemClick(ac.getChildAt(0), 0, 0); } });
        settle(1000);
        final android.app.AlertDialog form = com.fivecord.ui.Components.lastDialog;
        assertNotSame(modal, form);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            ((EditText) form.getWindow().getDecorView().findViewWithTag("opt_sides")).setText("20");
        }});
        settle(500);
        shotView(form.getWindow().getDecorView(), "89_slash_form");
        inst.runOnMainSync(new Runnable() { @Override public void run() { form.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"name\":\"sides\"") != null; } }, 20000);
        String sc = server.interaction("\"name\":\"sides\"");
        assertTrue(sc, sc.contains("\"type\":2") && sc.contains("\"value\":20") && sc.contains("\"id\":\"710000000000000001\""));

        // GIF tab: trending, tap one → its link is sent; then slowmode kicks in
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.findViewById(R.id.emoji).performClick(); } });
        settle(1500);
        final com.fivecord.ui.EmojiPicker picker = com.fivecord.ui.EmojiPicker.lastShown;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            picker.dialog().getWindow().getDecorView().findViewWithTag("tab_GIFs").performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return picker.itemCount() > 0; } }, 20000);
        settle(1500);
        shotView(picker.dialog().getWindow().getDecorView(), "90_gif_picker");
        inst.runOnMainSync(new Runnable() { @Override public void run() { picker.pickForTests(0); } });
        waitFor(new Check() { @Override public boolean ok() { return server.posted != null && server.posted.contains("cat-0"); } }, 20000);
        settle(1000);
        assertTrue("slowmode hint: " + input.getHint(), input.getHint().toString().startsWith("Slowmode"));
        shot(chat, "91_slowmode");

        // drafts survive leaving the chat
        inst.runOnMainSync(new Runnable() { @Override public void run() { input.setText("half-written thought"); chat.finish(); } });
        settle(1500);
        final ChatActivity again = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        assertEquals("half-written thought", ((EditText) again.findViewById(R.id.input)).getText().toString());
        inst.runOnMainSync(new Runnable() { @Override public void run() { ((EditText) again.findViewById(R.id.input)).setText(""); again.finish(); } });
        settle(800);
        app.prefs.setDraft(GENERAL, null);
        server.parityPage = false;
    }

    private void scrollTo(final ChatActivity chat, final ListView list, final String id) throws InterruptedException {
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            List<Message> ms = chat.loadedMessages();
            for (int i = 0; i < ms.size(); i++) if (id.equals(ms.get(i).id)) list.setSelection(i + list.getHeaderViewsCount());
        }});
        settle(1500);
    }

    private byte[] asset(String name) throws Exception {
        InputStream in = inst.getContext().getAssets().open(name);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
        in.close();
        return bo.toByteArray();
    }

    /** Send a tap (down + up) to a view, like a finger: for views that use touch listeners. */
    private void tap(final View v) {
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            long t = android.os.SystemClock.uptimeMillis();
            android.view.MotionEvent down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, v.getWidth() / 2f, v.getHeight() / 2f, 0);
            android.view.MotionEvent up = android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, v.getWidth() / 2f, v.getHeight() / 2f, 0);
            down.setLocation(v.getWidth() / 2f, v.getHeight() / 2f);
            v.dispatchTouchEvent(down);
            v.dispatchTouchEvent(up);
            down.recycle();
            up.recycle();
        }});
    }

    /** 3.4: voice messages out, videos, picture popup, DM top bar, typing bar, overlay screenshots, docs. */
    public void testV34() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setDraft(GENERAL, null);
        app.prefs.setLastSeenVersion(com.fivecord.BuildConfig.VERSION_NAME);
        server.page34 = true;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});

        // DM: profile picture + status dot in the top bar
        final ChatActivity dm = (ChatActivity) inst.startActivitySync(ChatActivity.intent(app, DM, null, "@Alice").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return dm.headerIcon != null && server.avatarHits.get() > 0; } }, 30000);
        settle(2500);
        shot(dm, "92_dm_header");
        inst.runOnMainSync(new Runnable() { @Override public void run() { dm.finish(); } });
        settle(800);

        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final View root = chat.getWindow().getDecorView();
        waitFor(new Check() { @Override public boolean ok() {
            for (Message m : chat.loadedMessages()) if ("400000000000000059".equals(m.id)) return true;
            return false;
        }}, 60000);
        settle(1500);
        final ListView list = (ListView) chat.findViewById(R.id.messages);

        // typing indicator sits under the list instead of covering the newest message
        inst.runOnMainSync(new Runnable() { @Override public void run() { app.store.typingStart(GENERAL, BOB, "bob"); } });
        settle(1200);
        final View typing = chat.findViewById(R.id.typing);
        assertEquals(View.VISIBLE, typing.getVisibility());
        int[] tl = new int[2], ll = new int[2];
        typing.getLocationOnScreen(tl);
        list.getLocationOnScreen(ll);
        assertTrue("typing bar below the list", tl[1] >= ll[1] + list.getHeight() - 1);
        shot(chat, "93_typing_bar");

        // video: inline first frame + play button, opens a player with controls
        scrollTo(chat, list, "400000000000000059");
        final View thumb = findByDesc(root, "Play video clip.mp4");
        assertNotNull("video thumbnail", thumb);
        shot(chat, "94_video_thumb");
        MediaActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { thumb.performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { MediaActivity m = MediaActivity.lastShown; return m != null && m.prepared; } }, 60000);
        settle(1500);
        shot(MediaActivity.lastShown, "95_video_player");
        inst.runOnMainSync(new Runnable() { @Override public void run() { MediaActivity.lastShown.finish(); } });
        settle(1200);

        // picture: popup viewer with a bar (close / save / share / open)
        scrollTo(chat, list, "400000000000000058");
        final View pic = findByDesc(root, "photo.png");
        assertNotNull("picture", pic);
        com.fivecord.ui.ImageActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { pic.performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { com.fivecord.ui.ImageActivity a = com.fivecord.ui.ImageActivity.lastShown; return a != null && a.loaded(); } }, 30000);
        settle(1500);
        final com.fivecord.ui.ImageActivity viewer = com.fivecord.ui.ImageActivity.lastShown;
        assertNotNull(viewer.getWindow().getDecorView().findViewWithTag("viewer_bar"));
        assertNotNull(viewer.getWindow().getDecorView().findViewWithTag("viewer_Save to gallery"));
        shot(viewer, "96_image_popup");
        inst.runOnMainSync(new Runnable() { @Override public void run() { viewer.finish(); } });
        settle(1200);

        // voice message: + menu → Voice message → record → send (attachments slot, PUT, message flag 8192)
        short[] pcm = new short[16000 * 2];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (9000 * Math.sin(2 * Math.PI * 220 * i / 16000.0) * (0.3 + 0.7 * Math.abs(Math.sin(i / 3000.0))));
        com.fivecord.ui.VoiceRecorder.testInput = pcm;
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.findViewById(R.id.attach).performClick(); } });
        settle(1200);
        final View sheetRoot = com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView();
        final View voiceItem = findText(sheetRoot, "Voice message");
        assertNotNull("voice message in the + menu", voiceItem);
        shotView(sheetRoot, "97a_plus_menu");
        inst.runOnMainSync(new Runnable() { @Override public void run() { ((View) voiceItem.getParent()).performClick(); } });
        settle(2500);
        assertNotNull("recording bar", root.findViewWithTag("voice_bar"));
        shot(chat, "97_recording");
        inst.runOnMainSync(new Runnable() { @Override public void run() { root.findViewWithTag("voice_send").performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.voicePost != null; } }, 30000);
        com.fivecord.ui.VoiceRecorder.testInput = null;
        assertTrue(server.voiceSlot, server.voiceSlot.contains("voice-message.ogg"));
        assertNotNull("uploaded", server.voiceFile);
        assertEquals("OggS", new String(server.voiceFile, 0, 4, "US-ASCII"));
        JSONObject vp = new JSONObject(server.voicePost);
        assertEquals(1 << 13, vp.getInt("flags"));
        JSONObject att = vp.getJSONArray("attachments").getJSONObject(0);
        assertTrue(att.toString(), att.getDouble("duration_secs") > 1.5 && att.getString("waveform").length() > 8);
        assertEquals("uploads/voice-message.ogg", att.getString("uploaded_filename"));
        settle(2000);
        inst.runOnMainSync(new Runnable() { @Override public void run() { list.setSelection(list.getCount() - 1); } });
        settle(1500);
        shot(chat, "98_voice_sent");

        // floating button above popups: open the message menu, tap the button → the sheet is in the picture
        app.prefs.setFloatShot(true);
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.FloatingShot.update(chat); } });
        settle(800);
        final View fab = com.fivecord.ui.FloatingShot.overlayView();
        assertNotNull("overlay button", fab);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            com.fivecord.ui.BottomSheet sh = new com.fivecord.ui.BottomSheet(chat).title("Message");
            sh.add(R.drawable.mi_reply, "Reply");
            sh.add(R.drawable.mi_content_copy, "Copy text");
            sh.add(R.drawable.mi_push_pin, "Pin message");
            sh.show(new com.fivecord.ui.BottomSheet.OnPick() { @Override public void onPick(String a) {} });
        }});
        settle(1500);
        com.fivecord.ui.Screenshot.lastPreview = null;
        tap(fab);
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.Screenshot.lastPreview != null; } }, 15000);
        saveBitmap(com.fivecord.ui.Screenshot.lastBitmap, "99_shot_with_sheet");
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            com.fivecord.ui.Screenshot.lastPreview.dismiss();
            com.fivecord.ui.BottomSheet.lastShown.dismiss();
        }});
        settle(800);

        // sensitive: a password on screen → asks first
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            EditText pw = new EditText(chat);
            pw.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            pw.setText("hunter2");
            new android.app.AlertDialog.Builder(chat).setTitle("Confirm your password").setView(pw).setPositiveButton("OK", null).show();
        }});
        settle(1200);
        com.fivecord.ui.Screenshot.lastConfirm = null;
        tap(fab);
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.Screenshot.lastConfirm != null; } }, 15000);
        settle(800);
        shotView(com.fivecord.ui.Screenshot.lastConfirm.getWindow().getDecorView(), "100_sensitive_confirm");
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.Screenshot.lastConfirm.dismiss(); } });
        app.prefs.setFloatShot(false);
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.FloatingShot.update(chat); chat.finish(); } });
        settle(1000);

        // roadmap + changelog + "what's new" once after an update
        final Activity road = inst.startActivitySync(new Intent(app, com.fivecord.ui.DocsActivity.class)
                .putExtra(com.fivecord.ui.DocsActivity.EXTRA_WHICH, com.fivecord.ui.DocsActivity.ROADMAP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        TextView pct = (TextView) road.getWindow().getDecorView().findViewWithTag("roadmap_percent");
        assertTrue(pct.getText().toString(), pct.getText().toString().matches("\\d+%"));
        shot(road, "101_roadmap");
        inst.runOnMainSync(new Runnable() { @Override public void run() { road.finish(); } });
        final Activity log = inst.startActivitySync(new Intent(app, com.fivecord.ui.DocsActivity.class)
                .putExtra(com.fivecord.ui.DocsActivity.EXTRA_WHICH, com.fivecord.ui.DocsActivity.CHANGELOG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        assertNotNull(log.getWindow().getDecorView().findViewWithTag("changelog_" + com.fivecord.BuildConfig.VERSION_NAME));
        shot(log, "102_changelog");
        inst.runOnMainSync(new Runnable() { @Override public void run() { log.finish(); } });
        app.prefs.setLastSeenVersion("3.3.0");
        com.fivecord.ui.DocsActivity.lastWhatsNew = null;
        final MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.DocsActivity.lastWhatsNew != null; } }, 15000);
        settle(1200);
        shotView(com.fivecord.ui.DocsActivity.lastWhatsNew.getWindow().getDecorView(), "103_whats_new");
        saveBitmap(captureWindows(main), "104_whats_new_popup");
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.DocsActivity.lastWhatsNew.dismiss(); main.finish(); } });
        settle(800);
        server.page34 = false;
    }

    /** 3.6: the rest of the Messages roadmap — super reactions, message requests, reminders, edit history. */
    /**
     * 3.7: the codec pack — offered for a video the phone can't play, downloaded, checked, played —
     * then spoilers on anything, alt text and clips. Needs the pack on the device first
     * (codecs/build.sh, then: adb push fivecodec-1-armeabi-v7a.zip /data/local/tmp/).
     */
    public void testV37() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setFloatShot(false);
        app.prefs.setLastSeenVersion(com.fivecord.BuildConfig.VERSION_NAME);
        app.prefs.setCodecAlways(false);
        com.fivecord.codec.Codecs.remove(app);
        com.fivecord.codec.Codecs.testBase = "http://127.0.0.1:" + server.port + "/codecs/";
        assertTrue("ARM build", com.fivecord.codec.Codecs.supported());

        // a damaged download is refused and nothing is installed
        server.codecDamaged = true;
        try {
            com.fivecord.codec.Codecs.download(app, null);
            fail("damaged pack accepted");
        } catch (java.io.IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("didn't match"));
        }
        assertFalse(com.fivecord.codec.Codecs.installed(app));
        server.codecDamaged = false;

        // AV1 in MKV: Android 5 can't, so the pack is offered
        server.extra = asset("av1.mkv");
        MediaActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            MediaActivity.playVideo(app, "http://127.0.0.1:" + server.port + "/extra.mov", "slop.mkv");
        }});
        waitFor(new Check() { @Override public boolean ok() {
            MediaActivity m = MediaActivity.lastShown;
            return m != null && m.getWindow().getDecorView().findViewWithTag("codec_download") != null;
        } }, 60000);
        final MediaActivity m1 = MediaActivity.lastShown;
        android.util.Log.i("5Cord/Test", "probe: " + m1.probe);
        settle(1000);
        shot(m1, "130_codec_offer");
        final View dl = m1.getWindow().getDecorView().findViewWithTag("codec_download");
        inst.runOnMainSync(new Runnable() { @Override public void run() { dl.performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return m1.nativeStarted; } }, 180000);
        assertTrue(com.fivecord.codec.Codecs.installed(app));
        assertTrue(m1.probe, m1.probe.contains("native=video=av1") && m1.probe.contains("audio=opus"));
        settle(4000);
        Bitmap cap = captureWindows(m1);
        saveBitmap(cap, "131_codec_av1");
        int[] at = new int[2];
        m1.video.getLocationOnScreen(at);
        int px = cap.getPixel(at[0] + m1.video.getWidth() / 4, at[1] + m1.video.getHeight() / 3);
        assertTrue("AV1 frame in the screenshot: " + Integer.toHexString(px), Color.red(px) + Color.green(px) + Color.blue(px) > 120);
        inst.runOnMainSync(new Runnable() { @Override public void run() { m1.finish(); } });
        settle(1500);

        // HEVC: Android 5 has a decoder, so its own player runs; "Play with codec pack" switches over
        server.extra = asset("hevc.mp4");
        MediaActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            MediaActivity.playVideo(app, "http://127.0.0.1:" + server.port + "/extra.mov", "slop.mp4");
        }});
        waitFor(new Check() { @Override public boolean ok() { MediaActivity m = MediaActivity.lastShown; return m != null && (m.prepared || m.nativeStarted); } }, 60000);
        final MediaActivity m2 = MediaActivity.lastShown;
        android.util.Log.i("5Cord/Test", "probe: " + m2.probe);
        if (!m2.nativeStarted) {
            final View sw = m2.getWindow().getDecorView().findViewWithTag("viewer_Play with codec pack");
            assertNotNull(sw);
            inst.runOnMainSync(new Runnable() { @Override public void run() { sw.performClick(); } });
            waitFor(new Check() { @Override public boolean ok() { return m2.nativeStarted; } }, 60000);
        }
        assertTrue(m2.probe, m2.probe.contains("native=video=hevc") && m2.probe.contains("audio=aac"));
        settle(4000);
        cap = captureWindows(m2);
        saveBitmap(cap, "132_codec_hevc");
        m2.video.getLocationOnScreen(at);
        px = cap.getPixel(at[0] + m2.video.getWidth() / 4, at[1] + m2.video.getHeight() / 3);
        assertTrue("HEVC frame in the screenshot: " + Integer.toHexString(px), Color.red(px) + Color.green(px) + Color.blue(px) > 120);
        inst.runOnMainSync(new Runnable() { @Override public void run() { m2.finish(); } });
        settle(1500);

        // HEVC Android can play: its own player first, then "Play with codec pack"; progress and seeking
        server.extra = asset("hevc_ok.mp4");
        MediaActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            MediaActivity.playVideo(app, "http://127.0.0.1:" + server.port + "/extra.mov", "fine.mp4");
        }});
        waitFor(new Check() { @Override public boolean ok() { MediaActivity m = MediaActivity.lastShown; return m != null && m.prepared; } }, 60000);
        final MediaActivity m3 = MediaActivity.lastShown;
        android.util.Log.i("5Cord/Test", "probe: " + m3.probe);
        assertFalse(m3.probe, m3.useNative);
        assertTrue(m3.probe, m3.probe.contains("video=video/hevc ") || m3.probe.contains("video=video/hevc audio"));
        final View sw3 = m3.getWindow().getDecorView().findViewWithTag("viewer_Play with codec pack");
        assertNotNull(sw3);
        inst.runOnMainSync(new Runnable() { @Override public void run() { sw3.performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return m3.nativeStarted; } }, 60000);
        final com.fivecord.codec.NativePlayer np = m3.nativePlayer();
        assertNotNull(np);
        assertEquals(10000, np.duration(), 200);
        long p1 = np.position();
        Thread.sleep(2000);
        long p2 = np.position();
        android.util.Log.i("5Cord/Test", "position " + p1 + " -> " + p2 + ", shown " + np.shown() + " dropped " + np.dropped());
        assertTrue("plays: " + p1 + " -> " + p2, p2 > p1 + 500);
        np.seekTo(7000);
        waitFor(new Check() { @Override public boolean ok() { return np.position() >= 7000 && np.shown() > 0; } }, 10000);
        Thread.sleep(1500);
        assertTrue("after seek: " + np.position(), np.position() >= 7300);
        waitFor(new Check() { @Override public boolean ok() { return np.ended(); } }, 15000);
        assertNotNull(np.grab());
        inst.runOnMainSync(new Runnable() { @Override public void run() { m3.finish(); } });
        settle(1500);

        // media: alt text, spoilers on anything, clips
        server.page37 = true;
        app.prefs.setDraft(GENERAL, null);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final View croot = chat.getWindow().getDecorView();
        waitFor(new Check() { @Override public boolean ok() {
            for (Message m : chat.loadedMessages()) if ("400000000000000374".equals(m.id)) return true;
            return false;
        }}, 60000);
        settle(1500);
        final ListView list = (ListView) chat.findViewById(R.id.messages);
        scrollTo(chat, list, "400000000000000372");
        settle(1500);
        shot(chat, "134_media_spoilers");
        assertNull("file name hidden", findTextContaining(croot, "plot.txt"));
        View spoilerVid = findText(croot, "SPOILER · video");
        View spoilerFile = findText(croot, "SPOILER · file");
        assertNotNull("spoiler over the video (flag)", spoilerVid);
        assertNotNull("spoiler over the file (name)", spoilerFile);
        final View sv = spoilerVid;
        inst.runOnMainSync(new Runnable() { @Override public void run() { sv.performClick(); } });
        settle(500);
        assertEquals(View.GONE, spoilerVid.getVisibility());
        final View sf = spoilerFile;
        inst.runOnMainSync(new Runnable() { @Override public void run() { sf.performClick(); } });
        settle(500);
        assertNull(findText(croot, "SPOILER · file"));
        assertNotNull(findTextContaining(croot, "SPOILER_plot.txt"));
        scrollTo(chat, list, "400000000000000371");
        settle(1500);
        final View alt = croot.findViewWithTag("alt_badge");
        assertNotNull("ALT badge", alt);
        ChatActivity.lastAlt = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { alt.performClick(); } });
        settle(800);
        assertNotNull(ChatActivity.lastAlt);
        assertNotNull(findText(ChatActivity.lastAlt.getWindow().getDecorView(), "A grey cat asleep on a Galaxy S4"));
        shot(chat, "135_alt_text");
        inst.runOnMainSync(new Runnable() { @Override public void run() { ChatActivity.lastAlt.dismiss(); } });
        scrollTo(chat, list, "400000000000000374");
        settle(1500);
        View clipBadge = croot.findViewWithTag("clip_badge");
        assertNotNull("clip badge", clipBadge);
        assertEquals("CLIP · Clutch ace", ((TextView) clipBadge).getText().toString());
        assertNotNull(findTextContaining(croot, "with Alice, bob"));
        shot(chat, "136_clip");

        // sending: alt text on a picture goes out as the attachment's description
        File pic = new File(app.getCacheDir(), "shot.png");
        Bitmap bm = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        bm.eraseColor(Color.rgb(200, 60, 60));
        FileOutputStream fo = new FileOutputStream(pic);
        bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
        final Uri picUri = Uri.fromFile(pic);
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.attach(java.util.Collections.singletonList(picUri)); } });
        waitFor(new Check() { @Override public boolean ok() { return chat.pendingCount() == 1; } }, 60000);
        settle(800);
        final View cell = croot.findViewWithTag("pending_shot.png");
        assertNotNull(cell);
        com.fivecord.ui.BottomSheet.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { cell.performClick(); } });
        settle(1000);
        final View addAlt = findText(com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView(), "Add description (alt text)");
        assertNotNull(addAlt);
        inst.runOnMainSync(new Runnable() { @Override public void run() { ((View) addAlt.getParent()).performClick(); } });
        settle(1000);
        final android.app.AlertDialog dd = ChatActivity.lastDescribe;
        assertNotNull(dd);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            ((EditText) dd.getWindow().getDecorView().findViewWithTag("describe_input")).setText("A red square");
            dd.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        }});
        settle(1000);
        assertNotNull(croot.findViewWithTag("pending_alt"));
        shot(chat, "137_pending_alt");
        server.uploadedFile = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.findViewById(R.id.send).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.uploadedFile != null; } }, 60000);
        assertTrue(server.uploadPayload, server.uploadPayload.contains("\"description\":\"A red square\""));
        settle(1500);
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });
        server.page37 = false;
        settle(800);

        // settings: installed, with the size
        final Activity data = inst.startActivitySync(SettingsActivity.page(app, "data").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        View row = data.getWindow().getDecorView().findViewWithTag("codec_pack");
        assertNotNull(row);
        assertTrue(((TextView) row.findViewWithTag("summary")).getText().toString().startsWith("Installed"));
        shot(data, "133_codec_settings");
        inst.runOnMainSync(new Runnable() { @Override public void run() { data.finish(); } });
        settle(800);
    }

    public void testV36() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setFloatShot(false);
        app.prefs.setLastSeenVersion(com.fivecord.BuildConfig.VERSION_NAME);
        final Store.ReadyData r = ready();
        final Channel req = ch("300000000000000061", Channel.DM, null, 0, null);
        req.guildId = null; req.messageRequest = true; req.lastMessageId = "400000000000000900";
        User zed = new User(); zed.id = "100000000000000061"; zed.username = "zed"; zed.globalName = "Zed";
        req.recipients.add(zed);
        r.privates.add(req);
        r.readStates.put(req.id, new String[]{"400000000000000100", "1"});
        final Channel spam = ch("300000000000000062", Channel.DM, null, 0, null);
        spam.guildId = null; spam.spam = true; spam.lastMessageId = "400000000000000901";
        User sp = new User(); sp.id = "100000000000000062"; sp.username = "free.nitro"; sp.globalName = "FREE NITRO";
        spam.recipients.add(sp);
        r.privates.add(spam);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(r);
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});

        // parsing: request flags and super reaction counts
        assertTrue(Channel.parse(new JSONObject("{\"id\":\"1\",\"type\":1,\"is_message_request\":true,\"is_message_request_timestamp\":\"2026-12-09T10:00:00+00:00\"}"), null).isRequest());
        assertTrue(Channel.parse(new JSONObject("{\"id\":\"2\",\"type\":1,\"flags\":32}"), null).spam);
        assertFalse(Channel.parse(new JSONObject("{\"id\":\"3\",\"type\":1}"), null).isRequest());
        List<com.fivecord.model.Reaction> rl = new ArrayList<>();
        com.fivecord.model.Reaction.parseInto(new JSONObject("{\"emoji\":{\"name\":\"🔥\"},\"count\":5,\"count_details\":{\"normal\":3,\"burst\":2},"
                + "\"me\":false,\"me_burst\":true,\"burst_colors\":[\"#FF7A00\",\"#FFD000\"]}"), rl);
        assertEquals(2, rl.size());
        assertEquals(3, rl.get(0).count);
        assertFalse(rl.get(0).burst);
        assertTrue(rl.get(1).burst && rl.get(1).me && rl.get(1).count == 2 && rl.get(1).colors.length == 2);
        // a request isn't counted as unread
        int unread = app.store.privateUnreadCount();
        req.mentionCount = 5;
        assertEquals(unread, app.store.privateUnreadCount());

        // DM list: one "Message requests" row instead of the request DMs
        app.prefs.setLastGuild(null);
        final MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(2000);
        final View reqRow = main.getWindow().getDecorView().findViewWithTag("row_requests");
        assertNotNull("requests row", reqRow);
        assertNull("request DMs stay out of the list", findText(main.getWindow().getDecorView(), "Zed"));
        shot(main, "116_dm_list_requests");
        com.fivecord.ui.MessageRequestsActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            android.widget.ListView lv = (android.widget.ListView) reqRow.getParent();
            lv.performItemClick(reqRow, lv.getPositionForView(reqRow), 0);
        }});
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.MessageRequestsActivity.lastShown != null && server.previewHits.get() > 0; } }, 15000);
        settle(1500);
        final com.fivecord.ui.MessageRequestsActivity mr = com.fivecord.ui.MessageRequestsActivity.lastShown;
        assertEquals(1, mr.count());
        assertNotNull(findTextContaining(mr.getWindow().getDecorView(), "still selling"));
        shot(mr, "117_message_requests");
        inst.runOnMainSync(new Runnable() { @Override public void run() { mr.setSpamTabForTests(true); } });
        settle(800);
        assertEquals(1, mr.count());
        shot(mr, "118_message_requests_spam");
        // ignore the spam one: confirm → DELETE → gone
        inst.runOnMainSync(new Runnable() { @Override public void run() { mr.getWindow().getDecorView().findViewWithTag("request_ignore").performClick(); } });
        settle(800);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            com.fivecord.ui.MessageRequestsActivity.lastConfirm.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return app.store.channel(spam.id) == null; } }, 15000);
        assertTrue(v3Call("DELETE", "/channels/" + spam.id + "/recipients/@me"));
        settle(600);
        assertEquals(0, mr.count());
        inst.runOnMainSync(new Runnable() { @Override public void run() { mr.setSpamTabForTests(false); } });
        settle(500);

        // open the request: Accept / Ignore instead of the message box; Accept → a normal DM
        final ChatActivity rc = (ChatActivity) inst.startActivitySync(ChatActivity.intent(app, req.id, null, req.title()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(2500);
        final View bar = rc.getWindow().getDecorView().findViewWithTag("request_bar");
        assertNotNull(bar);
        assertEquals(View.VISIBLE, bar.getVisibility());
        final View inputBar = (View) rc.findViewById(R.id.input).getParent();
        assertEquals(View.GONE, inputBar.getVisibility());
        shot(rc, "119_request_chat");
        inst.runOnMainSync(new Runnable() { @Override public void run() { bar.findViewWithTag("request_accept").performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return !req.isRequest(); } }, 15000);
        assertTrue(v3Call("PUT", "/channels/" + req.id + "/recipients/@me", "\"consent_status\":2"));
        settle(600);
        assertEquals(View.VISIBLE, inputBar.getVisibility());
        assertEquals(View.GONE, bar.getVisibility());
        inst.runOnMainSync(new Runnable() { @Override public void run() { rc.finish(); mr.finish(); } });
        settle(1000);
        assertNull("no requests left → no row", main.getWindow().getDecorView().findViewWithTag("row_requests"));
        inst.runOnMainSync(new Runnable() { @Override public void run() { main.finish(); } });
        settle(800);

        // super reaction: its own chip; tap adds yours (type=1), tap again removes it (/1/@me)
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return chat.loadedMessages().size() > 5; } }, 60000);
        settle(2000);
        final com.fivecord.model.Message last = chat.loadedMessages().get(chat.loadedMessages().size() - 1);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.reaction(GENERAL, last.id, com.fivecord.model.Emoji.unicode("🔥"), BOB, Store.REACTION_ADD, true, new int[]{0xFFFF7A00, 0xFFFFD000});
            app.store.reaction(GENERAL, last.id, com.fivecord.model.Emoji.unicode("🔥"), ALICE, Store.REACTION_ADD, false, null);
        }});
        settle(1200);
        final View burst = chat.getWindow().getDecorView().findViewWithTag("reaction_burst");
        assertNotNull("super reaction chip", burst);
        assertNotNull("normal chip next to it", chat.getWindow().getDecorView().findViewWithTag("reaction"));
        shot(chat, "120_super_reaction");
        int before = server.reactionCalls.size();
        inst.runOnMainSync(new Runnable() { @Override public void run() { burst.performClick(); } });
        settle(1500);
        String add = server.reactionCalls.get(before);
        assertTrue(add, add.startsWith("PUT ") && add.endsWith("/@me?type=1"));
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.getWindow().getDecorView().findViewWithTag("reaction_burst").performClick(); } });
        settle(1500);
        String del = server.reactionCalls.get(before + 1);
        assertTrue(del, del.startsWith("DELETE ") && del.endsWith("/1/@me"));

        // edit history: the earlier text is kept when an edit arrives
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            try {
                com.fivecord.model.Message ed = com.fivecord.model.Message.parse(new JSONObject().put("id", last.id).put("channel_id", GENERAL)
                        .put("content", "edited text").put("edited_timestamp", "2026-12-09T12:00:00+00:00")
                        .put("author", user(last.author.id, last.author.username, null)));
                app.store.messageUpdate(ed, true);
            } catch (Exception e) { throw new RuntimeException(e); }
        }});
        settle(800);
        assertEquals(1, app.store.editHistory(last.id).size());
        assertNotNull(findTextContaining(chat.getWindow().getDecorView(), "(edited)"));

        // Remind me: saved on Discord with due_at, an alarm here, listed under Reminders
        final long due = com.fivecord.Reminders.dueFor("In 1 hour", System.currentTimeMillis());
        com.fivecord.Reminders.set(app, last, GUILD, "#general", due, null);
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.Reminders.get(app, last.id) != null; } }, 15000);
        String put = server.savedCalls.get(server.savedCalls.size() - 1);
        assertTrue(put, put.startsWith("PUT ") && put.contains("/saved-messages/" + GENERAL + "/" + last.id) && put.contains("due_at"));
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });
        com.fivecord.ui.SavedActivity.lastShown = null;
        final Activity saved = inst.startActivitySync(new Intent(app, com.fivecord.ui.SavedActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { com.fivecord.ui.SavedActivity s = com.fivecord.ui.SavedActivity.lastShown; return s != null && s.count() == 1; } }, 15000);
        settle(1500);
        assertNotNull(findTextContaining(saved.getWindow().getDecorView(), "Due "));
        shot(saved, "121_reminders");
        inst.runOnMainSync(new Runnable() { @Override public void run() { saved.finish(); } });
        // the alarm going off: a notification, then the phone forgets it
        new com.fivecord.Reminders.Receiver().onReceive(app, new Intent("com.fivecord.REMIND").putExtra("m", last.id));
        assertNull(com.fivecord.Reminders.get(app, last.id));
        com.fivecord.Reminders.remove(app, GENERAL, last.id, null);
        waitFor(new Check() { @Override public boolean ok() { return server.savedCalls.get(server.savedCalls.size() - 1).startsWith("DELETE "); } }, 15000);
        settle(800);
    }

    private boolean v3Call(String method, String path, String... body) {
        for (String c : server.v3Calls) {
            if (!c.startsWith(method + " ") || !c.contains(path)) continue;
            boolean ok = true;
            for (String b : body) if (!c.contains(b)) ok = false;
            if (ok) return true;
        }
        return false;
    }

    private Bitmap captureWindows(final Activity a) throws Exception {
        final Bitmap[] out = new Bitmap[1];
        inst.runOnMainSync(new Runnable() { @Override public void run() { out[0] = com.fivecord.ui.Screenshot.captureForTests(a); } });
        return out[0];
    }

    private void saveBitmap(Bitmap b, String name) throws Exception {
        if (b == null) return; // the old emulator can't always take a system screenshot
        FileOutputStream fo = new FileOutputStream(new File(shots, name + ".png"));
        b.compress(Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
    }

    private static int countDesc(View v, String desc) {
        int n = desc.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription()) ? 1 : 0;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) n += countDesc(g.getChildAt(i), desc);
        }
        return n;
    }

    private static View findByDesc(View v, String desc) {
        if (desc.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View f = findByDesc(g.getChildAt(i), desc); if (f != null) return f; }
        }
        return null;
    }

    /** 3.5: typing avatars + custom phrase, DM title/profile tap, voice sheet, profile extras, picker, menu key, search, video. */
    public void testV35() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setFloatShot(false);
        app.prefs.setLastSeenVersion(com.fivecord.BuildConfig.VERSION_NAME);
        server.profileTheme = true;
        final Store.ReadyData r = ready();
        Guild g = r.guilds.get(0);
        final Channel voice = ch("300000000000000040", Channel.GUILD_VOICE, "Hangout", 5, CAT);
        g.channels.add(voice);
        Guild.Voice v1 = new Guild.Voice(); v1.userId = ALICE; v1.channelId = voice.id;
        v1.user = new User(); v1.user.id = ALICE; v1.user.username = "alice"; v1.user.globalName = "Alice";
        g.voice.put(ALICE, v1);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(r);
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});

        // custom typing phrase (Nitro), read from the event
        JSONObject ev = new JSONObject("{\"channel_id\":\"" + GENERAL + "\",\"user_id\":\"" + ALICE + "\",\"typing_indicator\":{\"emojis\":[\"x\"],\"text\":\"is yapping...\"}}");
        assertEquals("is yapping", com.fivecord.net.Gateway.customTyping(ev));
        assertNull(com.fivecord.net.Gateway.customTyping(new JSONObject("{\"channel_id\":\"1\",\"user_id\":\"2\"}")));

        // DM: title without "@", tap the top bar → profile (badges, 5Cord badge, connections, theme)
        Channel dmc = app.store.channel(DM);
        assertEquals("Alice", dmc.title());
        final ChatActivity dm = (ChatActivity) inst.startActivitySync(ChatActivity.intent(app, DM, null, dmc.title()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(2000);
        assertEquals("Alice", dm.getActionBar().getTitle().toString());
        com.fivecord.ui.ProfileSheet.lastDialog = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            View tb = dm.getWindow().getDecorView().findViewById(dm.getResources().getIdentifier("action_bar", "id", "android"));
            tb.performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.ProfileSheet.lastDialog != null && server.profileHits.get() > 0; } }, 20000);
        settle(2500);
        final View prof = com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView();
        assertNotNull("connections", prof.findViewWithTag("connection_github"));
        android.view.ViewGroup badges = (android.view.ViewGroup) prof.findViewWithTag("profile_badges");
        assertEquals(2, badges.getChildCount());
        assertNotNull("theme", com.fivecord.ui.ProfileSheet.lastTheme);
        shotView(prof, "105_profile_badges_theme");
        // More → Remove friend → confirm → DELETE
        inst.runOnMainSync(new Runnable() { @Override public void run() { prof.findViewWithTag("profile_more").performClick(); } });
        settle(1000);
        final View more = com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView();
        shotView(more, "106_profile_more");
        final View rm = findText(more, "Remove friend");
        assertNotNull(rm);
        inst.runOnMainSync(new Runnable() { @Override public void run() { ((View) rm.getParent()).performClick(); } });
        settle(800);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            com.fivecord.ui.ProfileSheet.lastConfirm.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() {
            for (String c : server.relCalls) if (c.startsWith("DELETE") && c.contains(ALICE)) return true;
            return false;
        }}, 15000);
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.lastDialog.dismiss(); } });
        // the 5Cord Creator badge
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            User rg = new User(); rg.id = "100000000000000555"; rg.username = "ri.gatoni"; rg.globalName = "rigatoni";
            com.fivecord.ui.ProfileSheet.show(dm, rg, null);
        }});
        settle(2000);
        assertNotNull(findByDesc(com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView(), "5Cord Creator"));
        shotView(com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView(), "107_creator_badge");
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.lastDialog.dismiss(); dm.finish(); } });
        settle(800);

        // typing: two pictures + "+1", "Alice, bob, and 1 more are typing…"; one person with a phrase
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(2500);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            User a = new User(); a.id = ALICE; a.username = "alice"; a.globalName = "Alice"; a.avatar = "a1b2c3d4";
            User b = new User(); b.id = BOB; b.username = "bob";
            User c = new User(); c.id = CAROL; c.username = "carol"; c.globalName = "Carol";
            app.store.typingStart(GENERAL, ALICE, "Alice", a, null);
            app.store.typingStart(GENERAL, BOB, "bob", b, null);
            app.store.typingStart(GENERAL, CAROL, "Carol", c, null);
        }});
        settle(1500);
        TextView tt = (TextView) chat.findViewById(R.id.typing_text);
        assertEquals("Alice, bob, and 1 more are typing…", tt.getText().toString());
        com.fivecord.ui.AvatarStack st = (com.fivecord.ui.AvatarStack) chat.findViewById(R.id.typing_avatars);
        assertEquals(2, st.pictures());
        assertEquals(1, st.more());
        shot(chat, "108_typing_avatars");
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });
        settle(800);
        final ChatActivity chat2 = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, RANDOM, GUILD, "#random").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(2000);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            User a = new User(); a.id = ALICE; a.username = "alice"; a.globalName = "Alice"; a.avatar = "a1b2c3d4";
            app.store.typingStart(RANDOM, ALICE, "Alice", a, "is yapping");
        }});
        settle(1200);
        assertEquals("Alice is yapping…", ((TextView) chat2.findViewById(R.id.typing_text)).getText().toString());
        shot(chat2, "109_custom_typing");

        // ⋮ is 5Cord's own menu; the Menu key opens/closes it, twice opens Search everything
        com.fivecord.ui.MenuKeys.lastShown = null;
        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_MENU);
        waitFor(new Check() { @Override public boolean ok() { android.app.Dialog d = com.fivecord.ui.MenuKeys.lastShown; return d != null && d.isShowing(); } }, 5000);
        settle(600);
        final android.app.Dialog menu = com.fivecord.ui.MenuKeys.lastShown;
        assertNotNull(menu.getWindow().getDecorView().findViewWithTag("menu_Jump to first unread"));
        saveBitmap(captureWindows(chat2), "110_custom_menu");
        assertEquals("one ⋮ only", 1, countDesc(chat2.getWindow().getDecorView(), "More options"));
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.MenuKeys.menuKey(chat2); } });
        settle(700);
        assertFalse("pressing Menu again closes it", menu.isShowing());
        com.fivecord.ui.SearchAllActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.MenuKeys.menuKey(chat2); com.fivecord.ui.MenuKeys.menuKey(chat2); } });
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.SearchAllActivity.lastShown != null; } }, 10000);
        settle(1500);
        final com.fivecord.ui.SearchAllActivity sa = com.fivecord.ui.SearchAllActivity.lastShown;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            ((EditText) sa.getWindow().getDecorView().findViewWithTag("search_all_box")).setText("a");
        }});
        settle(1000);
        assertTrue(sa.resultCount() > 0);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) sa.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            im.hideSoftInputFromWindow(sa.getWindow().getDecorView().getWindowToken(), 0);
        }});
        settle(1200);
        assertNotNull("results on screen", sa.getWindow().getDecorView().findViewWithTag("result_channel_" + DM));
        shot(sa, "111_search_all");
        inst.runOnMainSync(new Runnable() { @Override public void run() { sa.setFilterForTests("Servers"); } });
        settle(600);
        assertEquals(1, sa.resultCount()); // "a": Galaxy S4 Club (not Retro Phones)
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            ((EditText) sa.getWindow().getDecorView().findViewWithTag("search_all_box")).setText("");
            sa.setFilterForTests("Messages");
        }});
        settle(800);
        shot(sa, "112_search_messages");
        inst.runOnMainSync(new Runnable() { @Override public void run() { sa.finish(); chat2.finish(); } });
        settle(800);

        // voice channel: sheet with Join Voice (locked) and Open Chat
        final MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class)
                .putExtra(MainActivity.EXTRA_GUILD, GUILD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.VoiceSheet.show(main, app.store.channel(voice.id)); } });
        settle(1200);
        final View vs = com.fivecord.ui.VoiceSheet.lastShown.getWindow().getDecorView();
        assertNotNull(vs.findViewWithTag("voice_join"));
        saveBitmap(captureWindows(main), "113_voice_sheet");
        inst.runOnMainSync(new Runnable() { @Override public void run() { vs.findViewWithTag("voice_chat").performClick(); } });
        settle(2000);
        inst.runOnMainSync(new Runnable() { @Override public void run() { main.finish(); } });
        settle(1500);

        // in-app picker: a photo put in the gallery shows up and can be picked
        final Bitmap pic = Bitmap.createBitmap(300, 200, Bitmap.Config.RGB_565);
        new android.graphics.Canvas(pic).drawColor(Color.rgb(35, 165, 90));
        // (the test emulator may have no shared storage: then only the empty picker is checked)
        final boolean stored = android.provider.MediaStore.Images.Media.insertImage(app.getContentResolver(), pic, "5Cord test", "test") != null;
        final Activity picker = inst.startActivitySync(com.fivecord.ui.MediaPickerActivity.intent(app, 10).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if (stored) {
            waitFor(new Check() { @Override public boolean ok() { com.fivecord.ui.MediaPickerActivity p = com.fivecord.ui.MediaPickerActivity.lastShown; return p != null && p.count() > 0; } }, 20000);
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.MediaPickerActivity.lastShown.pickForTests(0); } });
        } else {
            settle(2500);
            assertNotNull(findTextContaining(picker.getWindow().getDecorView(), "Other apps"));
        }
        settle(1500);
        shot(picker, "114_media_picker");
        inst.runOnMainSync(new Runnable() { @Override public void run() { picker.finish(); } });
        settle(800);

        // video: the player says what's in the file, and a screenshot includes the picture
        server.extra = asset("video.mp4");
        MediaActivity.lastShown = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            MediaActivity.playVideo(app, "http://127.0.0.1:" + server.port + "/extra.mov", "clip.mp4");
        }});
        waitFor(new Check() { @Override public boolean ok() { MediaActivity m = MediaActivity.lastShown; return m != null && m.prepared; } }, 60000);
        settle(3000);
        final MediaActivity ma = MediaActivity.lastShown;
        android.util.Log.i("5Cord/Test", "probe: " + ma.probe);
        assertTrue(ma.probe, ma.probe.contains("video=video/avc") && ma.probe.contains("audio=audio/mp4a-latm"));
        Bitmap cap = captureWindows(ma);
        saveBitmap(cap, "115_video_screenshot");
        int[] at = new int[2];
        ma.video.getLocationOnScreen(at);
        int px = cap.getPixel(at[0] + ma.video.getWidth() / 4, at[1] + ma.video.getHeight() / 3);
        assertTrue("video frame in the screenshot: " + Integer.toHexString(px), Color.red(px) + Color.green(px) + Color.blue(px) > 120);
        inst.runOnMainSync(new Runnable() { @Override public void run() { ma.finish(); } });
        settle(1000);
        server.profileTheme = false;
    }

    public void testV3Features() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setCopyIds(true);
        server.v3Page = true;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});

        // categorized settings: the category list, then one page
        final Activity settings = inst.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        View root = settings.getWindow().getDecorView();
        for (String c : new String[]{"account", "privacy", "appearance", "chat", "notifications", "data", "advanced", "about"}) {
            assertNotNull("category " + c, root.findViewWithTag("cat_" + c));
        }
        shot(settings, "41_settings_categories");
        inst.runOnMainSync(new Runnable() { @Override public void run() { settings.finish(); } });
        final Activity chatPage = inst.startActivitySync(SettingsActivity.page(app, "chat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        assertNotNull(findText(chatPage.getWindow().getDecorView(), "Swipe to reply"));
        shot(chatPage, "42_settings_chat");
        inst.runOnMainSync(new Runnable() { @Override public void run() { chatPage.finish(); } });

        // quick switcher
        final MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.Switcher.open(main); } });
        settle(800);
        final android.app.Dialog sw = com.fivecord.ui.Switcher.lastShown;
        assertNotNull(sw);
        final List<EditText> edits = new ArrayList<>();
        collectEdits(sw.getWindow().getDecorView(), edits);
        inst.runOnMainSync(new Runnable() { @Override public void run() { edits.get(0).setText("ra"); } });
        settle(800);
        assertNotNull(findTextContaining(sw.getWindow().getDecorView(), "random"));
        shotView(sw.getWindow().getDecorView(), "43_switcher");
        inst.runOnMainSync(new Runnable() { @Override public void run() { sw.dismiss(); main.finish(); } });

        // chat: poll, invite card, spoiler
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return server.hits.get() >= 1; } }, 120000);
        final View chatRoot = chat.getWindow().getDecorView();
        waitFor(new Check() { @Override public boolean ok() { return findText(chatRoot, "Retro Phones Hub") != null; } }, 30000);
        settle(2000);
        assertNotNull(chatRoot.findViewWithTag("invite_retro"));
        assertNotNull(findTextContaining(chatRoot, "321 Online"));
        shot(chat, "43b_invite_card");
        final ListView list = (ListView) chat.findViewById(R.id.messages);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            List<Message> ms = chat.loadedMessages();
            for (int i = 0; i < ms.size(); i++) if ("400000000000000058".equals(ms.get(i).id)) list.setSelection(i + list.getHeaderViewsCount());
        }});
        settle(1500);
        assertNotNull(chatRoot.findViewWithTag("poll"));
        shot(chat, "44_poll_invite");
        inst.runOnMainSync(new Runnable() { @Override public void run() { chatRoot.findViewWithTag("poll_answer_1").performClick(); } });
        waitFor(new Check() { @Override public boolean ok() {
            for (String c : server.v3Calls) if (c.startsWith("PUT ") && c.contains("/polls/400000000000000058/answers/@me")) return true;
            return false;
        }}, 20000);
        String vote = null;
        for (String c : server.v3Calls) if (c.contains("/polls/")) vote = c;
        assertTrue(vote, vote.contains("\"answer_ids\":[\"1\"]"));
        settle(1500);
        assertNotNull(findText(chatRoot, "You voted"));
        shot(chat, "45_voted");
        // spoiler at the bottom
        inst.runOnMainSync(new Runnable() { @Override public void run() { list.setSelection(list.getCount() - 1); } });
        settle(1500);
        final View spoiler = chatRoot.findViewWithTag("spoiler");
        assertNotNull(spoiler);
        shot(chat, "46_spoiler");
        inst.runOnMainSync(new Runnable() { @Override public void run() { spoiler.performClick(); } });
        settle(1500);
        assertEquals("spoiler revealed", View.GONE, spoiler.getVisibility());

        // swipe left on the newest message → reply bar; mention toggle off → replied_user:false
        final int[] loc = new int[2];
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            View last = list.getChildAt(list.getChildCount() - 1);
            last.getLocationOnScreen(loc);
            loc[1] += Math.min(last.getHeight() / 2, 40);
        }});
        long t0 = android.os.SystemClock.uptimeMillis();
        float x0 = list.getWidth() * 0.8f, y = loc[1];
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, x0, y, 0));
        for (int k = 1; k <= 10; k++) {
            inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0 + k * 20, android.view.MotionEvent.ACTION_MOVE, x0 - k * 30, y, 0));
        }
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0 + 240, android.view.MotionEvent.ACTION_UP, x0 - 300, y, 0));
        settle(800);
        final TextView ping = (TextView) chat.findViewById(R.id.mode_ping);
        assertEquals(View.VISIBLE, ping.getVisibility());
        assertEquals("@ ON", ping.getText().toString());
        inst.runOnMainSync(new Runnable() { @Override public void run() { ping.performClick(); } });
        assertEquals("@ OFF", ping.getText().toString());
        shot(chat, "46b_swipe_reply");
        final EditText input = (EditText) chat.findViewById(R.id.input);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            input.setText("on my way");
            chat.findViewById(R.id.send).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return server.posted != null; } }, 30000);
        assertTrue(server.posted, server.posted.contains("\"message_id\":\"400000000000000060\""));
        assertTrue(server.posted, server.posted.contains("\"replied_user\":false"));
        settle(1500);

        // screenshots: clean (named and anonymous) and raw
        final List<Message> few = new ArrayList<>();
        for (Message m : chat.loadedMessages()) {
            if (m.id != null && m.id.compareTo("400000000000000055") >= 0 && m.id.compareTo("400000000000000059") <= 0) few.add(m);
        }
        String[] names = {"47_shot_clean", "48_shot_anon"};
        for (int k = 0; k < 2; k++) {
            final boolean anon = k == 1;
            com.fivecord.ui.Screenshot.lastPreview = null;
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.Screenshot.renderMessages(chat, few, anon); } });
            waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.Screenshot.lastPreview != null; } }, 20000);
            settle(500);
            Bitmap b = com.fivecord.ui.Screenshot.lastBitmap;
            assertTrue("height " + b.getHeight(), b.getHeight() > 200);
            FileOutputStream fo = new FileOutputStream(new File(shots, names[k] + ".png"));
            b.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
            shotView(com.fivecord.ui.Screenshot.lastPreview.getWindow().getDecorView(), names[k] + "_preview");
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.Screenshot.lastPreview.dismiss(); } });
        }
        com.fivecord.ui.Screenshot.lastPreview = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.Screenshot.raw(chat); } });
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.Screenshot.lastPreview != null; } }, 20000);
        Bitmap raw = com.fivecord.ui.Screenshot.lastBitmap;
        assertEquals(chatRoot.getWidth(), raw.getWidth());
        FileOutputStream fo = new FileOutputStream(new File(shots, "49_shot_raw.png"));
        raw.compress(Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.Screenshot.lastPreview.dismiss(); } });

        // profile sheet: note + copy ID (developer mode)
        final User alice = new User(); alice.id = ALICE; alice.username = "alice"; alice.globalName = "Alice";
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.show(chat, alice, GUILD); } });
        settle(1500);
        final View sheet = com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView();
        assertNotNull(findText(sheet, "Copy user ID"));
        inst.runOnMainSync(new Runnable() { @Override public void run() { sheet.findViewWithTag("note").performClick(); } });
        waitFor(new Check() { @Override public boolean ok() {
            for (String c : server.v3Calls) if (c.startsWith("GET ") && c.contains("/users/@me/notes/" + ALICE)) return true;
            return false;
        }}, 20000);
        settle(1000);
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.lastDialog.dismiss(); } });

        // bookmark a message, then the bookmarks screen lists it
        Bookmarks bm = new Bookmarks(app);
        for (Message m : bm.list()) bm.toggle(m);
        bm.toggle(few.get(0));
        assertTrue(bm.has(few.get(0).id));
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });
        final Activity marks = inst.startActivitySync(new Intent(app, com.fivecord.ui.BookmarksActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final ListView ml = findList(marks);
        waitFor(new Check() { @Override public boolean ok() { return ml.getCount() == 1; } }, 10000);
        settle(1000);
        shot(marks, "50_bookmarks");
        inst.runOnMainSync(new Runnable() { @Override public void run() { marks.finish(); } });
        bm.toggle(few.get(0));

        // mentions inbox
        final Activity mentions = inst.startActivitySync(new Intent(app, com.fivecord.ui.MentionsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final ListView mlist = findList(mentions);
        waitFor(new Check() { @Override public boolean ok() { return mlist.getCount() == 2; } }, 20000);
        settle(1500);
        shot(mentions, "51_mentions");
        inst.runOnMainSync(new Runnable() { @Override public void run() { mentions.finish(); } });
        app.prefs.setCopyIds(false);
    }

    public void testFloatingShot() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setFloatShot(true);
        app.prefs.setFloatPos(1f, 0.6f);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        final MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        // Android 5: the button is its own window above everything (menus and popups too)
        final View fab = com.fivecord.ui.FloatingShot.overlayView();
        assertNotNull("floating button", fab);
        assertNull("not inside the screen as well", main.getWindow().getDecorView().findViewWithTag(com.fivecord.ui.FloatingShot.TAG));
        android.util.DisplayMetrics dm = app.getResources().getDisplayMetrics();
        float m = 10 * dm.density;
        int[] at = new int[2];
        fab.getLocationOnScreen(at);
        assertEquals(dm.widthPixels - fab.getWidth() - m, at[0], 2f); // right edge
        saveBitmap(screen(), "52_floating_button");

        // drag it toward the bottom-left: it snaps into the corner and remembers it
        float sx = at[0] + fab.getWidth() / 2f, sy = at[1] + fab.getHeight() / 2f;
        float ex = 60, ey = dm.heightPixels - 70;
        long t0 = android.os.SystemClock.uptimeMillis();
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, sx, sy, 0));
        for (int k = 1; k <= 10; k++) {
            inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0 + k * 20, android.view.MotionEvent.ACTION_MOVE,
                    sx + (ex - sx) * k / 10f, sy + (ey - sy) * k / 10f, 0));
        }
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0 + 220, android.view.MotionEvent.ACTION_UP, ex, ey, 0));
        settle(1000);
        assertEquals(0f, app.prefs.floatX());
        assertEquals(1f, app.prefs.floatY());
        fab.getLocationOnScreen(at);
        assertEquals(m, at[0], 2f);
        assertEquals(dm.heightPixels - fab.getHeight() - m, at[1], 2f);
        saveBitmap(screen(), "53_floating_button_corner");

        // tap → raw screenshot, without the button in it
        final float cx = at[0] + fab.getWidth() / 2f, cy = at[1] + fab.getHeight() / 2f;
        com.fivecord.ui.Screenshot.lastPreview = null;
        t0 = android.os.SystemClock.uptimeMillis();
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, cx, cy, 0));
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0 + 60, android.view.MotionEvent.ACTION_UP, cx, cy, 0));
        waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.Screenshot.lastPreview != null; } }, 10000);
        Bitmap raw = com.fivecord.ui.Screenshot.lastBitmap;
        int px = raw.getPixel((int) cx, (int) cy);
        assertTrue("button left out: " + Integer.toHexString(px), Color.blue(px) < 150);
        assertEquals(View.VISIBLE, fab.getVisibility());
        saveBitmap(raw, "54_floating_raw");
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.Screenshot.lastPreview.dismiss(); } });
        settle(500);

        // long-press hides it
        t0 = android.os.SystemClock.uptimeMillis();
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, cx, cy, 0));
        Thread.sleep(android.view.ViewConfiguration.getLongPressTimeout() + 400);
        inst.sendPointerSync(android.view.MotionEvent.obtain(t0, t0 + 1000, android.view.MotionEvent.ACTION_UP, cx, cy, 0));
        settle(500);
        assertFalse(app.prefs.floatShot());
        assertNull(com.fivecord.ui.FloatingShot.overlayView());
        inst.runOnMainSync(new Runnable() { @Override public void run() { main.finish(); } });

        // Settings → Appearance brings it back
        final Activity look = inst.startActivitySync(SettingsActivity.page(app, "appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1500);
        final View lr = look.getWindow().getDecorView();
        assertNull(com.fivecord.ui.FloatingShot.overlayView());
        final android.widget.Switch sw = (android.widget.Switch) lr.findViewWithTag("switch:Floating screenshot button");
        assertNotNull(sw);
        assertFalse(sw.isChecked());
        inst.runOnMainSync(new Runnable() { @Override public void run() { sw.performClick(); } });
        settle(800);
        assertTrue(app.prefs.floatShot());
        assertNotNull(com.fivecord.ui.FloatingShot.overlayView());
        shot(look, "55_floating_setting");
        inst.runOnMainSync(new Runnable() { @Override public void run() { sw.performClick(); } });
        settle(500);
        assertFalse(app.prefs.floatShot());
        assertNull(com.fivecord.ui.FloatingShot.overlayView());
        inst.runOnMainSync(new Runnable() { @Override public void run() { look.finish(); } });
    }

    /** The real screen, overlay windows included (shell screencap through UiAutomation). */
    private Bitmap screen() throws Exception {
        return inst.getUiAutomation().takeScreenshot();
    }

    // ---- themes -------------------------------------------------------------------------

    public void testThemes() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        server.v3Page = true;
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        try {
            int n = 60;
            for (String id : com.fivecord.util.Palette.IDS) {
                if (id.equals("custom")) com.fivecord.util.Palette.saveCustom(app, "dark", 0xFFFF9800, 0xFF3E2723, 0xFF263238);
                else com.fivecord.util.Palette.set(app, id);
                assertEquals(id, com.fivecord.util.Palette.get().id);
                final MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                settle(1500);
                shot(main, (n++) + "_theme_" + id + "_main");
                inst.runOnMainSync(new Runnable() { @Override public void run() { main.finish(); } });
                final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                        ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                final ListView list = (ListView) chat.findViewById(R.id.messages);
                waitFor(new Check() { @Override public boolean ok() { return list.getCount() > 10; } }, 60000);
                inst.runOnMainSync(new Runnable() { @Override public void run() {
                    List<Message> ms = chat.loadedMessages();
                    for (int i = 0; i < ms.size(); i++) if ("400000000000000058".equals(ms.get(i).id)) list.setSelection(i + list.getHeaderViewsCount());
                }});
                settle(2000);
                shot(chat, (n++) + "_theme_" + id + "_chat");
                inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });
            }

            // settings: theme cards, icon picker, custom editor, color picker
            com.fivecord.util.Palette.set(app, "touchwiz_light");
            final Activity look = inst.startActivitySync(SettingsActivity.page(app, "appearance").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(1500);
            View lr = look.getWindow().getDecorView();
            for (String id : com.fivecord.util.Palette.IDS) assertNotNull("card " + id, lr.findViewWithTag("theme_" + id));
            assertNotNull(lr.findViewWithTag("icon_TouchWiz"));
            shot(look, (n++) + "_theme_settings");
            inst.runOnMainSync(new Runnable() { @Override public void run() { look.finish(); } });
            final Activity custom = inst.startActivitySync(SettingsActivity.page(app, "custom_theme").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(1500);
            final View cr = custom.getWindow().getDecorView();
            shot(custom, (n++) + "_theme_custom_editor");
            inst.runOnMainSync(new Runnable() { @Override public void run() { cr.findViewWithTag("color_Accent").performClick(); } });
            settle(1500);
            Class<?> tv = Class.forName("com.fivecord.ui.ThemeViews");
            java.lang.reflect.Field f = tv.getDeclaredField("lastPicker");
            f.setAccessible(true);
            final android.app.AlertDialog picker = (android.app.AlertDialog) f.get(null);
            assertNotNull(picker);
            final View pr = picker.getWindow().getDecorView();
            inst.runOnMainSync(new Runnable() { @Override public void run() { pr.findViewWithTag("swatch_ff009688").performClick(); } });
            settle(500);
            assertEquals("#009688", ((EditText) pr.findViewWithTag("hex")).getText().toString());
            shotView(pr, (n++) + "_theme_color_picker");
            inst.runOnMainSync(new Runnable() { @Override public void run() { picker.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); } });
            waitFor(new Check() { @Override public boolean ok() { return "custom".equals(com.fivecord.util.Palette.get().id); } }, 10000);
            assertEquals(0xFF009688, com.fivecord.util.Palette.get().accent);
            settle(2500);
            inst.runOnMainSync(new Runnable() { @Override public void run() { custom.finish(); } });

            // app icon switching
            assertEquals("Classic", com.fivecord.ui.LauncherIcon.current(app));
            com.fivecord.ui.LauncherIcon.set(app, "TouchWiz");
            assertEquals("TouchWiz", com.fivecord.ui.LauncherIcon.current(app));
            Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            assertNotNull(launch);
            assertTrue(launch.getComponent().getClassName(), launch.getComponent().getClassName().endsWith("LauncherTouchWiz"));
        } finally {
            com.fivecord.ui.LauncherIcon.set(app, "Classic");
            com.fivecord.util.Palette.set(app, "discord_dark");
        }
    }

    // ---- threads and forums ------------------------------------------------------------

    public void testThreadsAndForums() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
            Channel forum = ch(FORUM, Channel.GUILD_FORUM, "help", 4, CAT);
            forum.topic = "Ask anything about your **S4**. One question per post.";
            Channel.Tag q = new Channel.Tag();
            q.id = "800000000000000001"; q.name = "Question"; q.emoji = "❓";
            forum.availableTags.add(q);
            app.store.channelUpsert(forum);
            Channel t = ch(THREAD, Channel.PUBLIC_THREAD, "S4 battery tips", 0, GENERAL);
            t.joined = true;
            t.lastMessageId = "400000000000000061";
            app.store.channelUpsert(t); // routed to threadUpsert
        }});
        // the joined thread is listed right under #general, the forum with the channels
        List<Channel> rows = app.store.channelRows(app.store.guild(GUILD));
        int gen = -1, th = -1, fo = -1;
        for (int k = 0; k < rows.size(); k++) {
            if (rows.get(k).id.equals(GENERAL)) gen = k;
            if (rows.get(k).id.equals(THREAD)) th = k;
            if (rows.get(k).id.equals(FORUM)) fo = k;
        }
        assertTrue("thread after #general", gen >= 0 && th == gen + 1);
        assertTrue("forum listed", fo >= 0);
        assertTrue("can send in threads", Perms.has(app.store.channel(THREAD).myPerms, Perms.SEND_MESSAGES));

        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setClassName(app.getPackageName(), MainActivity.class.getName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity main = inst.startActivitySync(i);
        settle(1500);
        final ListView guilds = (ListView) main.findViewById(R.id.guilds);
        inst.runOnMainSync(new Runnable() { @Override public void run() { guilds.performItemClick(guilds.getChildAt(1), 1, 0); } });
        settle(2500);
        shot(main, "25_threads_in_list");

        // forum posts
        final Activity forum = inst.startActivitySync(new Intent(app, com.fivecord.ui.ThreadsActivity.class)
                .putExtra("channel_id", FORUM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final ListView posts = findList(forum);
        waitFor(new Check() { @Override public boolean ok() { return posts.getCount() == 2; } }, 30000);
        settle(1500);
        shot(forum, "26_forum");

        // new post: fill the dialog and press Post
        final View fab = forum.getWindow().getDecorView().findViewWithTag("fab");
        assertNotNull(fab);
        inst.runOnMainSync(new Runnable() { @Override public void run() { fab.performClick(); } });
        settle(1000);
        final android.app.AlertDialog dlg = com.fivecord.ui.ThreadsActivity.lastDialog;
        assertNotNull(dlg);
        final List<EditText> fields = new ArrayList<>();
        collectEdits(dlg.getWindow().getDecorView(), fields);
        assertEquals(2, fields.size());
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            fields.get(0).setText("Screen burn-in fix?");
            fields.get(1).setText("My AMOLED has a ghost of the nav bar.");
        }});
        shotView(dlg.getWindow().getDecorView(), "27_new_post");
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return server.createdThread != null; } }, 30000);
        JSONObject body = new JSONObject(server.createdThread);
        assertEquals("Screen burn-in fix?", body.getString("name"));
        assertEquals("My AMOLED has a ghost of the nav bar.", body.getJSONObject("message").getString("content"));
        waitFor(new Check() { @Override public boolean ok() {
            ChatActivity c = ChatActivity.lastCreated;
            return c != null && NEW_POST.equals(c.channelId());
        }}, 20000);
        final ChatActivity post = ChatActivity.lastCreated;
        settle(2000);
        assertTrue("post chat can send", post.findViewById(R.id.input).isEnabled());
        inst.runOnMainSync(new Runnable() { @Override public void run() { post.finish(); forum.finish(); } });

        // a joined thread: chat opens, then leave it from the menu
        final ChatActivity chat = (ChatActivity) inst.startActivitySync(ChatActivity.intent(app, THREAD, GUILD, "# S4 battery tips")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return server.hits.get() >= 1; } }, 60000);
        settle(2500);
        assertTrue(chat.findViewById(R.id.input).isEnabled());
        shot(chat, "28_thread_chat");
        assertTrue(inst.invokeMenuActionSync(chat, 102, 0));
        waitFor(new Check() { @Override public boolean ok() { return server.threadMembership.contains("DELETE"); } }, 20000);
        settle(500);
        assertFalse(app.store.channel(THREAD).joined);
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); main.finish(); } });
    }

    private static void collectEdits(View v, List<EditText> out) {
        if (v instanceof EditText) out.add((EditText) v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int k = 0; k < g.getChildCount(); k++) collectEdits(g.getChildAt(k), out);
        }
    }

    // ---- presence, status, friends ----------------------------------------------------

    public void testFriendsAndStatus() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.prefs.setDmAvatars(true);
            app.store.applyReady(ready());
        }});
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setClassName(app.getPackageName(), MainActivity.class.getName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity main = inst.startActivitySync(i);
        settle(1500);
        final ListView guilds = (ListView) main.findViewById(R.id.guilds);
        inst.runOnMainSync(new Runnable() { @Override public void run() { guilds.performItemClick(guilds.getChildAt(0), 0, 0); } });
        settle(4000);
        final ListView dms = (ListView) main.findViewById(R.id.channels);
        assertEquals("friends", ((Channel) dms.getItemAtPosition(0)).id);
        shot(main, "29_dm_presence");

        // status menu: pick Idle (PATCH /users/@me/settings)
        com.fivecord.ui.BottomSheet.lastShown = null;
        assertTrue(inst.invokeMenuActionSync(main, R.id.action_profile, 0));
        settle(1500);
        final android.app.Dialog sheet = com.fivecord.ui.BottomSheet.lastShown;
        assertNotNull(sheet);
        shotView(sheet.getWindow().getDecorView(), "30_status_sheet");
        clickText(sheet.getWindow().getDecorView(), "Idle");
        waitFor(new Check() { @Override public boolean ok() { return !server.settingsPatches.isEmpty(); } }, 20000);
        assertTrue(server.settingsPatches.get(0), server.settingsPatches.get(0).contains("\"status\":\"idle\""));
        assertEquals("idle", app.store.myStatus);

        // custom status
        com.fivecord.ui.BottomSheet.lastShown = null;
        assertTrue(inst.invokeMenuActionSync(main, R.id.action_profile, 0));
        settle(1500);
        clickText(com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView(), "Set a custom status");
        settle(1500);
        final android.app.AlertDialog cs = com.fivecord.ui.StatusSheet.lastDialog;
        assertNotNull(cs);
        final List<EditText> f = new ArrayList<>();
        collectEdits(cs.getWindow().getDecorView(), f);
        inst.runOnMainSync(new Runnable() { @Override public void run() { f.get(0).setText("Testing 5Cord"); } });
        settle(500);
        shotView(cs.getWindow().getDecorView(), "31_custom_status");
        inst.runOnMainSync(new Runnable() { @Override public void run() { cs.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.settingsPatches.size() >= 2; } }, 20000);
        assertTrue(server.settingsPatches.get(1), server.settingsPatches.get(1).contains("Testing 5Cord"));
        assertEquals("Testing 5Cord", app.store.myCustomText);
        settle(1000);
        shot(main, "32_my_status");

        // friends: opens on Pending because Carol sent a request
        final com.fivecord.ui.FriendsActivity fr = (com.fivecord.ui.FriendsActivity) inst.startActivitySync(
                new Intent(app, com.fivecord.ui.FriendsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(3000);
        assertEquals(2, fr.rowCount()); // incoming Carol, outgoing dave
        shot(fr, "33_friends_pending");
        final ListView fl = findList(fr);
        inst.runOnMainSync(new Runnable() { @Override public void run() { fl.getChildAt(0).findViewById(R.id.action1).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() {
            Store.Relationship c = app.store.relationship(CAROL);
            return c != null && c.type == Store.Relationship.FRIEND;
        } }, 20000);
        assertTrue(server.relCalls.get(0), server.relCalls.get(0).startsWith("PUT /api/v9/users/@me/relationships/" + CAROL));

        // Online tab: Alice (online) and bob (idle)
        inst.runOnMainSync(new Runnable() { @Override public void run() { fr.getWindow().getDecorView().findViewWithTag("tab_0").performClick(); } });
        settle(2000);
        assertEquals(2, fr.rowCount());
        shot(fr, "34_friends_online");

        // add a friend by username: unknown name -> error, then a real one
        inst.runOnMainSync(new Runnable() { @Override public void run() { fr.getWindow().getDecorView().findViewWithTag("fab").performClick(); } });
        settle(1500);
        final android.app.AlertDialog add = com.fivecord.ui.FriendsActivity.lastDialog;
        final List<EditText> af = new ArrayList<>();
        collectEdits(add.getWindow().getDecorView(), af);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            af.get(0).setText("nobody");
            add.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return af.get(0).getError() != null; } }, 20000);
        settle(800);
        shotView(add.getWindow().getDecorView(), "35_add_friend_error");
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            af.get(0).setText("@Frank_S4");
            add.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return !add.isShowing(); } }, 20000);
        String last = server.relCalls.get(server.relCalls.size() - 1);
        assertTrue(last, last.startsWith("POST /api/v9/users/@me/relationships") && last.contains("\"username\":\"frank_s4\""));
        for (final Activity a : new Activity[]{fr, main}) inst.runOnMainSync(new Runnable() { @Override public void run() { a.finish(); } });
        settle(1000);
    }

    // ---- login, accounts, offline cache, look & feel -----------------------------------

    public void testLoginAccountsOffline() throws Exception {
        inst.runOnMainSync(new Runnable() { @Override public void run() { app.prefs.clearAll(); app.store.clear(); } });
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        Intent li = new Intent(app, com.fivecord.ui.LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity login = inst.startActivitySync(li);
        settle(1500);
        shot(login, "36_login");
        final EditText email = (EditText) login.findViewById(R.id.email);
        final EditText pw = (EditText) login.findViewById(R.id.password);
        final TextView error = (TextView) login.findViewById(R.id.error);

        // wrong password -> Discord's field error
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            email.setText("bad@example.com"); pw.setText("hunter2"); login.findViewById(R.id.login_password).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return error.getText().toString().contains("invalid"); } }, 20000);
        assertEquals("Login or password is invalid.", error.getText().toString());
        // captcha -> explained, points at the token tab
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            email.setText("captcha@example.com"); pw.setText("hunter2"); login.findViewById(R.id.login_password).performClick();
        }});
        waitFor(new Check() { @Override public boolean ok() { return error.getText().toString().contains("captcha"); } }, 20000);

        // right password -> two-factor step -> wrong code -> right code -> logged in
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            email.setText("me@example.com"); pw.setText("correct horse"); login.findViewById(R.id.login_password).performClick();
        }});
        final View mfa = login.findViewById(R.id.mfa_section);
        waitFor(new Check() { @Override public boolean ok() { return mfa.getVisibility() == View.VISIBLE; } }, 20000);
        assertEquals("", pw.getText().toString()); // password not kept around
        final EditText code = (EditText) login.findViewById(R.id.mfa_code);
        inst.runOnMainSync(new Runnable() { @Override public void run() { login.findViewById(R.id.mfa_sms).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() {
            return ((TextView) login.findViewById(R.id.mfa_help)).getText().toString().contains("+*******1234"); } }, 20000);
        inst.runOnMainSync(new Runnable() { @Override public void run() { code.setText("654321"); login.findViewById(R.id.mfa_verify).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return error.getText().toString().contains("code"); } }, 20000);
        settle(500);
        shot(login, "37_two_factor");
        inst.runOnMainSync(new Runnable() { @Override public void run() { code.setText("123 456"); login.findViewById(R.id.mfa_verify).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return "mfa-token-0123456789abcdef".equals(app.prefs.token()); } }, 20000);
        String sms = null;
        for (String c : server.authCalls) if (c.contains("/auth/mfa/sms ") || c.contains("/auth/mfa/sms {")) sms = c;
        assertNotNull(server.authCalls.toString(), sms);
        assertEquals(1, app.accounts().size());
        assertEquals(ME, app.accountId());
        for (String c : server.authCalls) assertFalse("password must only go to /auth/login", !c.contains("/auth/login") && c.contains("correct horse"));
        settle(1500);

        // add a second account with a token, then switch back and log out of it
        // (an action so Android doesn't treat it as the first login screen's task and just resume that)
        final Activity add = inst.startActivitySync(new Intent(app, com.fivecord.ui.LoginActivity.class).setAction("add_account")
                .putExtra(com.fivecord.ui.LoginActivity.EXTRA_ADD_ACCOUNT, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(1000);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            add.findViewById(R.id.tab_token).performClick();
            ((EditText) add.findViewById(R.id.token)).setText("second-token-abcdefghijklmnopqrstuvwxyz");
        }});
        settle(500);
        shot(add, "38_add_account_token");
        inst.runOnMainSync(new Runnable() { @Override public void run() { add.findViewById(R.id.login).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return app.accounts().size() == 2; } }, 20000);
        assertEquals("second-token-abcdefghijklmnopqrstuvwxyz", app.prefs.token());
        inst.runOnMainSync(new Runnable() { @Override public void run() { app.switchAccount("mfa-token-0123456789abcdef"); } });
        assertEquals("mfa-token-0123456789abcdef", app.prefs.token());
        final boolean[] still = new boolean[1];
        inst.runOnMainSync(new Runnable() { @Override public void run() { still[0] = app.logout(); } });
        assertTrue(still[0]);
        assertEquals(1, app.accounts().size());
        assertEquals("second-token-abcdefghijklmnopqrstuvwxyz", app.prefs.token());

        // offline cache: READY trimmed (no session id, no member lists) and parsed back
        JSONObject readyJson = new JSONObject()
                .put("session_id", "secret-session").put("user", user(ME, "me", "Me"))
                .put("guilds", new JSONArray().put(new JSONObject().put("id", GUILD).put("name", "Galaxy S4 Club").put("owner_id", ALICE)
                        .put("roles", new JSONArray().put(new JSONObject().put("id", GUILD).put("name", "@everyone").put("permissions", "1024")))
                        .put("channels", new JSONArray().put(new JSONObject().put("id", GENERAL).put("type", 0).put("name", "general")))
                        .put("members", new JSONArray().put(new JSONObject().put("user", user(BOB, "bob", null)).put("roles", new JSONArray()))
                                .put(new JSONObject().put("user", user(ME, "me", "Me")).put("roles", new JSONArray().put(ROLE_MOD))))
                        .put("presences", new JSONArray().put(new JSONObject().put("user", new JSONObject().put("id", BOB)).put("status", "online")))))
                .put("private_channels", new JSONArray());
        JSONObject trimmed = com.fivecord.net.Gateway.trimForCache(readyJson, ME);
        assertFalse(trimmed.has("session_id"));
        assertEquals(1, trimmed.getJSONArray("guilds").getJSONObject(0).getJSONArray("members").length());
        assertFalse(trimmed.getJSONArray("guilds").getJSONObject(0).has("presences"));
        Store.ReadyData back = com.fivecord.net.Gateway.parseReady(new JSONObject(trimmed.toString()));
        assertEquals("Galaxy S4 Club", back.guilds.get(0).name);
        assertEquals(java.util.Collections.singletonList(ROLE_MOD), back.guilds.get(0).myRoles);

        // offline chat: saved messages are shown when the network fails
        inst.runOnMainSync(new Runnable() { @Override public void run() { app.store.applyReady(ready()); } });
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        Activity chat1 = inst.startActivitySync(ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final ListView l1 = (ListView) chat1.findViewById(R.id.messages);
        waitFor(new Check() { @Override public boolean ok() { return l1.getCount() > 10; } }, 60000);
        settle(1500); // saved on the cache thread
        final Activity c1 = chat1;
        inst.runOnMainSync(new Runnable() { @Override public void run() { c1.finish(); } });
        server.dropMessages = true;
        com.fivecord.util.Palette.set(app, "amoled");
        app.prefs.setCompact(true);
        Activity chat2 = inst.startActivitySync(ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        final ListView l2 = (ListView) chat2.findViewById(R.id.messages);
        final ChatActivity cc = (ChatActivity) chat2;
        waitFor(new Check() { @Override public boolean ok() { return cc.historyHeader().startsWith("Offline"); } }, 90000);
        assertTrue(l2.getCount() > 10);
        settle(2000);
        shot(chat2, "39_offline_amoled_compact");
        server.dropMessages = false;
        com.fivecord.util.Palette.set(app, "discord_dark");
        app.prefs.setCompact(false);
        final Activity c2 = chat2;
        inst.runOnMainSync(new Runnable() { @Override public void run() { c2.finish(); add.finish(); login.finish(); } });
        settle(1000);
    }

    /** Click the row holding a TextView with exactly this text (bottom sheets, menus). */
    private void clickText(final View root, final String text) {
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            View t = findText(root, text);
            assertNotNull("no view with text " + text, t);
            ((View) t.getParent()).performClick();
        }});
    }

    private static View findTextContaining(View v, String text) {
        if (v instanceof TextView && ((TextView) v).getText().toString().contains(text)) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View r = findTextContaining(g.getChildAt(i), text); if (r != null) return r; }
        }
        return null;
    }

    private static View findText(View v, String text) {
        if (v instanceof TextView && text.equals(((TextView) v).getText().toString())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { View r = findText(g.getChildAt(i), text); if (r != null) return r; }
        }
        return null;
    }

    public void testMembersAndProfiles() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setDmAvatars(true);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
            // what GUILD_MEMBER_LIST_UPDATE would deliver: Moderators (hoisted), Online, Offline
            List<Store.ListOp> ops = new ArrayList<>();
            Store.ListOp sync = new Store.ListOp();
            sync.op = "SYNC";
            sync.start = 0;
            sync.end = 99;
            sync.items = new ArrayList<>();
            sync.items.add(group(ROLE_MOD, 1));
            sync.items.add(member(ALICE, "alice", "Alice", "Alice (mod)", ROLE_MOD, "online", "Playing Snake"));
            sync.items.add(group("online", 2));
            sync.items.add(member(BOB, "bob", null, null, null, "dnd", "\uD83C\uDFA7 Do not disturb please"));
            sync.items.add(member(ME, "me", "Me", null, null, "idle", null));
            sync.items.add(group("offline", 1));
            sync.items.add(member("100000000000000004", "carol", "Carol", null, null, "offline", null));
            ops.add(sync);
            app.store.memberListUpdate(GUILD, "everyone", 4, 3, ops);
            app.store.presenceUpdate(ALICE, "online", "Playing Snake");
            app.store.presenceUpdate(BOB, "idle", null);
        }});
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setClassName(app.getPackageName(), MainActivity.class.getName());
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        final Activity main = inst.startActivitySync(i);
        settle(2000);
        final ListView guilds = (ListView) main.findViewById(R.id.guilds);
        inst.runOnMainSync(new Runnable() { @Override public void run() { guilds.performItemClick(guilds.getChildAt(0), 0, 0); } });
        settle(5000);
        shot(main, "15_dm_collage");

        Activity members = inst.startActivitySync(new Intent(app, com.fivecord.ui.MembersActivity.class)
                .putExtra("channel_id", GENERAL).putExtra("guild_id", GUILD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(5000);
        shot(members, "16_server_members");
        assertEquals(7, findList(members).getCount());

        Activity gc = inst.startActivitySync(new Intent(app, com.fivecord.ui.MembersActivity.class)
                .putExtra("channel_id", "300000000000000011").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(4000);
        shot(gc, "17_group_members");
        assertEquals(4, findList(gc).getCount()); // header + me + alice + bob

        // tap Alice -> profile sheet (GET /users/:id/profile)
        final ListView gl = findList(gc);
        com.fivecord.ui.ProfileSheet.lastDialog = null;
        inst.runOnMainSync(new Runnable() { @Override public void run() { gl.performItemClick(gl.getChildAt(2), 2, 2); } });
        waitFor(new Check() { @Override public boolean ok() { return server.profileHits.get() >= 1; } }, 60000);
        settle(4000);
        shotView(com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView(), "18_profile");
        inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.lastDialog.dismiss(); } });
        for (final Activity a : new Activity[]{gc, members, main}) inst.runOnMainSync(new Runnable() { @Override public void run() { a.finish(); } });
        settle(1500);
    }

    private static ListView findList(Activity a) {
        return findList(a.getWindow().getDecorView());
    }

    private static ListView findList(View v) {
        if (v instanceof ListView) return (ListView) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { ListView l = findList(g.getChildAt(i)); if (l != null) return l; }
        }
        return null;
    }

    static Store.ListItem group(String id, int count) {
        Store.ListItem x = new Store.ListItem();
        x.groupId = id;
        x.groupCount = count;
        return x;
    }

    static Store.ListItem member(String id, String name, String global, String nick, String role, String status, String activity) {
        Store.ListItem x = new Store.ListItem();
        x.user = new User();
        x.user.id = id;
        x.user.username = name;
        x.user.globalName = global;
        if (id.equals(ALICE)) x.user.avatar = "a1b2c3d4";
        x.nick = nick;
        x.roles = new ArrayList<>();
        if (role != null) x.roles.add(role);
        x.status = status;
        x.activity = activity;
        return x;
    }

    // ---- DM avatars + image upload --------------------------------------------------

    public void testDmAvatarsAndUpload() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setDmAvatars(true);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});

        // a big "camera photo" (3000x2000) that must be downscaled to 2048px before upload
        File pick = new File(app.getFilesDir(), "camera photo.jpg");
        Bitmap big = Bitmap.createBitmap(3000, 2000, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(big);
        c.drawColor(Color.rgb(35, 120, 70));
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTextSize(400);
        c.drawText("UPLOAD", 300, 1200, p);
        FileOutputStream fo = new FileOutputStream(pick);
        big.compress(Bitmap.CompressFormat.JPEG, 92, fo);
        fo.close();
        big.recycle();

        final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                ChatActivity.intent(app, DM, null, "Alice").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor(new Check() { @Override public boolean ok() { return server.hits.get() >= 1; } }, 120000);
        settle(3000);
        // the newest rows are my own grouped messages (no avatar); scroll to Alice/Bob
        final ListView list = (ListView) chat.findViewById(R.id.messages);
        inst.runOnMainSync(new Runnable() { @Override public void run() { list.setSelectionFromTop(10, 0); } });
        waitFor(new Check() { @Override public boolean ok() { return server.customAvatar && server.avatarHits.get() >= 2; } }, 60000);
        settle(4000);
        shot(chat, "8_dm_avatars");
        // the first visible row with a header shows a loaded avatar
        boolean sawAvatar = false;
        for (int i = 0; i < list.getChildCount(); i++) {
            ImageView av = (ImageView) list.getChildAt(i).findViewById(R.id.avatar);
            if (av != null && av.getVisibility() == View.VISIBLE && av.getDrawable() != null) sawAvatar = true;
        }
        assertTrue("avatar shown in DM", sawAvatar);
        assertTrue("custom avatar fetched", server.customAvatar);

        final Uri uri = Uri.fromFile(pick);
        File notes = new File(app.getCacheDir(), "notes ü.txt");
        FileOutputStream no = new FileOutputStream(notes);
        no.write("hello from 5Cord".getBytes("UTF-8"));
        no.close();
        final Uri notesUri = Uri.fromFile(notes);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            chat.attach(java.util.Arrays.asList(uri, notesUri));
        }});
        waitFor(new Check() { @Override public boolean ok() { return chat.pendingCount() == 2; } }, 60000);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            list.setSelection(list.getCount() - 1);
            ((EditText) chat.findViewById(R.id.input)).setText("photo from my S4");
        }});
        settle(1500);
        shot(chat, "9_attach_ready");
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.findViewById(R.id.send).performClick(); } });
        waitFor(new Check() { @Override public boolean ok() { return server.uploadedFile != null; } }, 120000);
        assertTrue(server.uploadPayload, server.uploadPayload.contains("photo from my S4"));
        assertTrue(server.uploadPayload, server.uploadPayload.contains("\"filename\":\"camera_photo.jpg\""));
        assertEquals("camera_photo.jpg", server.uploadName);
        assertEquals("image/jpeg", server.uploadType);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(server.uploadedFile, 0, server.uploadedFile.length, o);
        assertEquals(2048, o.outWidth);
        assertEquals(1365, o.outHeight);
        // second file: sent as-is, real name in payload_json, ASCII-safe name in the part header
        assertTrue(server.uploadPayload, server.uploadPayload.contains("\"filename\":\"notes_ü.txt\""));
        assertEquals("notes__.txt", server.upload2Name);
        assertEquals("text/plain", server.upload2Type);
        assertEquals("hello from 5Cord", new String(server.upload2, "UTF-8"));
        settle(4000);
        shot(chat, "10_uploaded");
        assertFalse(chat.hasPendingImage());
        assertEquals(View.GONE, chat.findViewById(R.id.attach_bar).getVisibility());

        // toggle off: no avatar column
        app.prefs.setDmAvatars(false);
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat.finish(); } });
        final Activity chat2 = inst.startActivitySync(
                ChatActivity.intent(app, DM, null, "Alice").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        settle(5000);
        ListView l2 = (ListView) chat2.findViewById(R.id.messages);
        assertTrue(l2.getChildCount() > 1);
        for (int i = 0; i < l2.getChildCount(); i++) {
            View av = l2.getChildAt(i).findViewById(R.id.avatar);
            if (av != null) assertEquals(View.GONE, av.getVisibility());
        }
        shot(chat2, "11_dm_no_avatars");
        app.prefs.setDmAvatars(true);
        // leave no activity behind: a later startActivitySync into the same task would never return
        inst.runOnMainSync(new Runnable() { @Override public void run() { chat2.finish(); } });
        settle(1500);
    }

    // ---- helpers ------------------------------------------------------------------

    interface Check { boolean ok(); }

    private void waitFor(Check c, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!c.ok() && System.currentTimeMillis() < end) Thread.sleep(200);
        if (!c.ok()) {
            // show where every thread is, to tell a hang from a slow emulator
            for (java.util.Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                StringBuilder sb = new StringBuilder("thread " + e.getKey().getName() + " " + e.getKey().getState());
                StackTraceElement[] st = e.getValue();
                for (int i = 0; i < Math.min(st.length, 25); i++) sb.append("\n    at ").append(st[i]);
                android.util.Log.w("5Cord/Hang", sb.toString());
            }
        }
        assertTrue("timed out", c.ok());
    }

    private void settle(long ms) throws InterruptedException {
        inst.waitForIdleSync();
        Thread.sleep(ms);
        inst.waitForIdleSync();
    }

    /** Lottie stickers, APNG and GIF frames render (contact sheet saved as 40_anim.png). */
    public void testAnimations() throws Exception {
        android.content.res.AssetManager am = inst.getContext().getAssets();
        String[] files = am.list("anim");
        java.util.List<com.fivecord.util.anim.AnimDrawable.Frames> list = new java.util.ArrayList<>();
        java.util.List<String> names = new java.util.ArrayList<>();
        for (String f : files) {
            java.io.InputStream in = am.open("anim/" + f);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            long t0 = android.os.SystemClock.uptimeMillis();
            Object[] src = com.fivecord.util.anim.AnimLoader.decode(bo.toByteArray());
            assertNotNull("decode " + f, src);
            Object o = src[0];
            com.fivecord.util.anim.AnimDrawable.Frames fr = o instanceof com.fivecord.util.anim.ApngFrames.Data
                    ? new com.fivecord.util.anim.ApngFrames((com.fivecord.util.anim.ApngFrames.Data) o)
                    : (com.fivecord.util.anim.AnimDrawable.Frames) o;
            assertTrue("animated " + f, fr.duration() > 0);
            android.util.Log.i("5Cord/AnimTest", f + " parsed in " + (android.os.SystemClock.uptimeMillis() - t0) + " ms, "
                    + fr.width() + "x" + fr.height() + " " + fr.duration() + " ms");
            list.add(fr);
            names.add(f);
        }
        int cell = 160, cols = 4;
        Bitmap sheet = Bitmap.createBitmap(cell * cols, cell * list.size(), Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(sheet);
        sc.drawColor(0xFF313338);
        for (int i = 0; i < list.size(); i++) {
            com.fivecord.util.anim.AnimDrawable.Frames fr = list.get(i);
            long renderMs = 0;
            boolean anyDiff = false;
            int[] prevPx = null;
            for (int k = 0; k < cols; k++) {
                long t = (fr.duration() * k / cols + 137 * k) % fr.duration();
                Bitmap b = Bitmap.createBitmap(fr.width(), fr.height(), Bitmap.Config.ARGB_8888);
                long t0 = android.os.SystemClock.uptimeMillis();
                fr.render(new Canvas(b), t);
                renderMs += android.os.SystemClock.uptimeMillis() - t0;
                int[] px = new int[b.getWidth() * b.getHeight()];
                b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
                int opaque = 0;
                for (int p : px) if ((p >>> 24) != 0) opaque++;
                assertTrue(names.get(i) + " frame " + k + " is empty", opaque > px.length / 100);
                if (prevPx != null && !Arrays.equals(prevPx, px)) anyDiff = true;
                prevPx = px;
                float s = Math.min(cell / (float) b.getWidth(), cell / (float) b.getHeight());
                Bitmap sb = Bitmap.createScaledBitmap(b, Math.max(1, (int) (b.getWidth() * s)), Math.max(1, (int) (b.getHeight() * s)), true);
                sc.drawBitmap(sb, k * cell, i * cell, null);
            }
            assertTrue(names.get(i) + " doesn't move", anyDiff);
            android.util.Log.i("5Cord/AnimTest", names.get(i) + " avg render " + (renderMs / cols) + " ms/frame");
        }
        FileOutputStream f = new FileOutputStream(new File(shots, "40_anim.png"));
        sheet.compress(Bitmap.CompressFormat.PNG, 100, f);
        f.close();
    }

    private void shotView(final View root, String name) throws Exception {
        final Bitmap[] holder = new Bitmap[1];
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            Bitmap bm = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(bm));
            holder[0] = bm;
        }});
        FileOutputStream f = new FileOutputStream(new File(shots, name + ".png"));
        holder[0].compress(Bitmap.CompressFormat.PNG, 100, f);
        f.close();
    }

    private void shot(final Activity a, String name) throws Exception {
        final Bitmap[] holder = new Bitmap[1];
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            View root = a.getWindow().getDecorView();
            Bitmap bm = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(bm));
            holder[0] = bm;
        }});
        Bitmap b = holder[0];
        FileOutputStream f = new FileOutputStream(new File(shots, name + ".png"));
        b.compress(Bitmap.CompressFormat.PNG, 100, f);
        f.close();
    }

    static List<String> samples() {
        return Arrays.asList(
                "**Bold**, *italic*, __underline__, ~~strike~~ and ***both***",
                "`inline code`, a link https://example.com/path and a [masked link](https://example.org)",
                "```java\nint x = 1;\nSystem.out.println(x);\n```",
                "> quoted text\nnormal line after the quote",
                "Hey <@" + ME + "> look at <#" + RANDOM + ">, <@&" + ROLE_MOD + "> <:pepe:123456789012345678> <t:1700000000:R>",
                "# Big header\n||spoiler|| text and an escaped \\*star\\*",
                "snake_case_words_stay_plain and 2*3*4 math",
                "");
    }

    static JSONObject user(String id, String name, String global) throws Exception {
        JSONObject u = new JSONObject().put("id", id).put("username", name).put("discriminator", "0");
        if (global != null) u.put("global_name", global);
        if (id.equals(ALICE)) u.put("avatar", "a1b2c3d4");
        return u;
    }

    /** A snowflake for a moment in time. */
    static String sf(long ms) { return String.valueOf((ms - 1420070400000L) << 22); }

    static JSONObject msg(String id, String author, String content, JSONObject extra) throws Exception {
        String name = author.equals(ME) ? "me" : author.equals(ALICE) ? "alice" : "bob";
        JSONObject m = new JSONObject().put("id", id).put("channel_id", GENERAL).put("guild_id", GUILD)
                .put("type", 0).put("content", content).put("author", user(author, name, name.equals("alice") ? "Alice" : null))
                .put("mentions", new JSONArray()).put("attachments", new JSONArray()).put("embeds", new JSONArray());
        if (content.contains("<@" + ME + ">")) m.put("mentions", new JSONArray().put(user(ME, "me", "Me")));
        if (extra != null) {
            JSONArray names = extra.names();
            for (int i = 0; names != null && i < names.length(); i++) m.put(names.getString(i), extra.get(names.getString(i)));
        }
        return m;
    }

    static JSONObject threadJson(String id, String parent, String name, int count) throws Exception {
        return new JSONObject().put("id", id).put("type", 11).put("guild_id", GUILD).put("parent_id", parent).put("name", name)
                .put("owner_id", ALICE).put("message_count", count).put("last_message_id", id)
                .put("thread_metadata", new JSONObject().put("archived", false).put("locked", false)
                        .put("archive_timestamp", "2026-12-07T10:00:00.000000+00:00"));
    }

    static Store.ReadyData ready() {
        Store.ReadyData r = new Store.ReadyData();
        r.me = new User(); r.me.id = ME; r.me.username = "me"; r.me.globalName = "Me";
        Guild g = new Guild();
        g.id = GUILD; g.name = "Galaxy S4 Club"; g.ownerId = ALICE;
        Role everyone = new Role(); everyone.id = GUILD; everyone.permissions = Perms.VIEW_CHANNEL | Perms.SEND_MESSAGES | Perms.READ_MESSAGE_HISTORY | Perms.ADD_REACTIONS | Perms.ATTACH_FILES
                | Perms.SEND_MESSAGES_IN_THREADS | (1L << 35) /* CREATE_PUBLIC_THREADS */;
        Role mod = new Role(); mod.id = ROLE_MOD; mod.name = "Moderators"; mod.color = 0x2ECC71; mod.position = 1;
        g.roles.put(everyone.id, everyone); g.roles.put(mod.id, mod);
        com.fivecord.model.Emoji pepe = com.fivecord.model.Emoji.custom(PEPE, "pepe", false);
        pepe.guildId = GUILD;
        g.emojis.add(pepe);
        g.myRoles = new ArrayList<>();
        g.channels.add(ch(CAT, Channel.GUILD_CATEGORY, "Text channels", 0, null));
        Channel gen = ch(GENERAL, 0, "general", 0, CAT); gen.lastMessageId = "400000000000000060"; g.channels.add(gen);
        Channel news = ch(NEWS, 5, "announcements", 1, CAT); news.lastMessageId = "400000000000000500"; g.channels.add(news);
        Channel secret = ch(SECRET, 0, "mods-only", 2, CAT);
        Overwrite deny = new Overwrite(); deny.id = GUILD; deny.type = 0; deny.deny = Perms.VIEW_CHANNEL;
        secret.overwrites.add(deny); g.channels.add(secret);
        Channel rnd = ch(RANDOM, 0, "random", 3, CAT); rnd.lastMessageId = "400000000000000700"; g.channels.add(rnd);
        r.guilds.add(g);
        Guild g2 = new Guild(); g2.id = "200000000000000002"; g2.name = "Retro Phones"; g2.myRoles = new ArrayList<>();
        Role e2 = new Role(); e2.id = g2.id; e2.permissions = Perms.VIEW_CHANNEL; g2.roles.put(e2.id, e2);
        Channel g2c = ch("300000000000000020", 0, "chat", 0, null); g2c.lastMessageId = "400000000000000900"; g2.channels.add(g2c);
        r.guilds.add(g2);
        r.readStates.put(GENERAL, new String[]{"400000000000000060", "0"});
        r.readStates.put(NEWS, new String[]{"400000000000000100", "0"});
        r.readStates.put(RANDOM, new String[]{"400000000000000100", "2"});
        r.readStates.put("300000000000000020", new String[]{"400000000000000100", "0"});
        Channel dm = ch(DM, Channel.DM, null, 0, null); dm.guildId = null; dm.lastMessageId = "400000000000000800";
        User alice = new User(); alice.id = ALICE; alice.username = "alice"; alice.globalName = "Alice";
        dm.recipients.add(alice);
        r.privates.add(dm);
        r.readStates.put(DM, new String[]{"400000000000000100", "1"});
        Channel group = ch("300000000000000011", Channel.GROUP_DM, "Weekend plans", 0, null); group.guildId = null;
        User bob = new User(); bob.id = BOB; bob.username = "bob";
        group.recipients.add(alice); group.recipients.add(bob); group.lastMessageId = "400000000000000300";
        r.privates.add(group);
        r.relationships.add(rel(ALICE, 1, "alice", "Alice"));
        r.relationships.add(rel(BOB, 1, "bob", null));
        r.relationships.add(rel(CAROL, 3, "carol", "Carol"));
        r.relationships.add(rel(DAVE, 4, "dave", null));
        r.relationships.add(rel(EVE, 2, "eve", null));
        r.presences.put(ALICE, "online");
        r.activities.put(ALICE, "Playing Snake");
        r.presences.put(BOB, "idle");
        r.status = "online";
        return r;
    }

    static Store.Relationship rel(String id, int type, String name, String global) {
        Store.Relationship x = new Store.Relationship();
        x.id = id; x.type = type;
        x.user = new User(); x.user.id = id; x.user.username = name; x.user.globalName = global;
        if (id.equals(ALICE)) x.user.avatar = "a1b2c3d4";
        return x;
    }

    static Channel ch(String id, int type, String name, int pos, String parent) {
        Channel c = new Channel();
        c.id = id; c.type = type; c.name = name; c.position = pos; c.parentId = parent; c.guildId = GUILD;
        return c;
    }

    /** Minimal HTTP/1.1 server imitating the Discord endpoints the app uses. */

    // ---- 3.8: voice calls in DMs ----------------------------------------------------

    /**
     * Outgoing DM call against a mock voice gateway (WebSocket v8) and a mock media server (UDP):
     * join, ring, identify, IP discovery, select protocol, transport encryption, Speaking before
     * audio, audio both ways (the media server echoes our tone back as Alice), mute (silence frames
     * + speaking off), hang up; then an incoming call that's declined.
     */
    public void testVoice() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        assertTrue("libfivevoice loads on this phone", com.fivecord.voice.VoiceNative.load());
        assertTrue("DAVE v1 available", com.fivecord.voice.VoiceNative.daveMaxVersion() >= 1);

        final MockVoice voice = new MockVoice();
        voice.start();
        com.fivecord.voice.VoiceConnection.urlOverride = "ws://127.0.0.1:" + voice.wsPort;
        com.fivecord.voice.AudioIO.testToneHz = 440;
        final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
        try {
            final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                    ChatActivity.intent(app, DM, null, "Alice").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2500);
            shot(chat, "38_dm_call_button");
            Instrumentation.ActivityMonitor callScreen = inst.addMonitor(CallActivity.class.getName(), null, false);
            assertTrue("call button in a DM", inst.invokeMenuActionSync(chat, 111, 0));
            waitFor(new Check() { @Override public boolean ok() { return calls.state() == com.fivecord.voice.Calls.State.CONNECTING; } }, 10000);
            assertEquals(DM, calls.channelId());
            assertEquals(ALICE, calls.peerId());

            // The main gateway answers op 4 with our voice state and the voice server.
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try {
                    calls.onVoiceState(new JSONObject().put("user_id", ME).put("channel_id", DM).put("session_id", "vsess"));
                    calls.onVoiceServer(new JSONObject().put("channel_id", DM).put("guild_id", JSONObject.NULL)
                            .put("token", "vtoken").put("endpoint", "127.0.0.1:" + voice.wsPort));
                } catch (Exception e) { throw new RuntimeException(e); }
            }});
            waitFor(new Check() { @Override public boolean ok() { return !server.callCalls.isEmpty(); } }, 10000);
            assertTrue("rang Alice once: " + server.callCalls, server.callCalls.get(0).startsWith("/call/ring")
                    && server.callCalls.size() == 1);

            waitFor(new Check() { @Override public boolean ok() { return voice.identify != null; } }, 20000);
            JSONObject id = voice.identify;
            assertEquals(DM, id.optString("server_id"));
            assertEquals(ME, id.optString("user_id"));
            assertEquals("vsess", id.optString("session_id"));
            assertEquals("vtoken", id.optString("token"));
            assertTrue(id.optInt("max_dave_protocol_version") >= 1);
            waitFor(new Check() { @Override public boolean ok() { return voice.select != null; } }, 20000);
            assertEquals("udp", voice.select.optString("protocol"));
            assertEquals("aead_aes256_gcm_rtpsize", voice.select.optJSONObject("data").optString("mode"));
            assertEquals(voice.discoveredPort, voice.select.optJSONObject("data").optInt("port"));
            waitFor(new Check() { @Override public boolean ok() {
                return calls.state() == com.fivecord.voice.Calls.State.OUTGOING; } }, 20000);
            assertEquals(0, calls.daveVersion());

            // Alice picks up.
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try { calls.onVoiceState(new JSONObject().put("user_id", ALICE).put("channel_id", DM).put("session_id", "a")); }
                catch (Exception e) { throw new RuntimeException(e); }
            }});
            assertEquals(com.fivecord.voice.Calls.State.CONNECTED, calls.state());

            waitFor(new Check() { @Override public boolean ok() { return voice.opusIn.get() >= 40; } }, 30000);
            assertTrue("Speaking (op 5) went out before any audio", voice.speakingBeforeAudio);
            assertEquals("no undecryptable packets", 0, voice.badPackets.get());
            final boolean[] heard = {false};
            waitFor(new Check() { @Override public boolean ok() {
                inst.runOnMainSync(new Runnable() { @Override public void run() { heard[0] |= calls.peerSpeaking(); } });
                return heard[0]; } }, 15000);
            assertTrue("Alice's (echoed) audio plays", heard[0]);

            final Activity screen = callScreen.waitForActivityWithTimeout(10000);
            assertNotNull("the call button opens the call screen", screen);
            inst.removeMonitor(callScreen);
            settle(1500);
            shot(screen, "38_call_connected");
            View status = screen.getWindow().getDecorView().findViewWithTag("call_status");
            assertTrue(((TextView) status).getText().toString().matches("\\d+:\\d\\d"));

            // Speaker: the phone really switches route (needs MODIFY_AUDIO_SETTINGS), and it's remembered.
            final android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(android.content.Context.AUDIO_SERVICE);
            assertEquals(android.media.AudioManager.MODE_IN_COMMUNICATION, am.getMode());
            assertFalse(am.isSpeakerphoneOn());
            final View spk = screen.getWindow().getDecorView().findViewWithTag("call_speaker");
            inst.runOnMainSync(new Runnable() { @Override public void run() { spk.performClick(); } });
            assertTrue("speaker on", am.isSpeakerphoneOn());
            assertTrue(app.prefs.callSpeaker());
            settle(800);
            shot(screen, "38_call_speaker");
            inst.runOnMainSync(new Runnable() { @Override public void run() { spk.performClick(); } });
            assertFalse("speaker off", am.isSpeakerphoneOn());

            // Mute: five silence frames, then Speaking off, then nothing.
            final View mute = screen.getWindow().getDecorView().findViewWithTag("call_mute");
            inst.runOnMainSync(new Runnable() { @Override public void run() { mute.performClick(); } });
            assertTrue(calls.muted());
            waitFor(new Check() { @Override public boolean ok() { return voice.speakingOff; } }, 10000);
            assertTrue("silence frames before stopping: " + voice.silenceIn.get(), voice.silenceIn.get() >= 5);
            int after = voice.opusIn.get();
            settle(1500);
            assertEquals("muted: no more voice", after, voice.opusIn.get());
            settle(500);
            shot(screen, "38_call_muted");

            View hang = screen.getWindow().getDecorView().findViewWithTag("call_hangup");
            final View hangF = hang;
            inst.runOnMainSync(new Runnable() { @Override public void run() { hangF.performClick(); } });
            assertEquals(com.fivecord.voice.Calls.State.IDLE, calls.state());
            waitFor(new Check() { @Override public boolean ok() { return voice.closed; } }, 10000);
            assertEquals("Alice answered: no stop-ringing", 1, server.callCalls.size());
            waitFor(new Check() { @Override public boolean ok() { return screen.isDestroyed(); } }, 15000);
            assertTrue("the call screen closes after hanging up", screen.isDestroyed());

            // Incoming: CALL_CREATE ringing me; the call screen comes up; decline.
            Instrumentation.ActivityMonitor ringScreen = inst.addMonitor(CallActivity.class.getName(), null, false);
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try {
                    calls.onCall("CALL_CREATE", new JSONObject().put("channel_id", DM)
                            .put("ringing", new JSONArray().put(ME))
                            .put("voice_states", new JSONArray().put(new JSONObject().put("user_id", ALICE).put("channel_id", DM))));
                } catch (Exception e) { throw new RuntimeException(e); }
            }});
            assertEquals(com.fivecord.voice.Calls.State.INCOMING, calls.state());
            final Activity ring = ringScreen.waitForActivityWithTimeout(15000);
            assertNotNull("an incoming call opens the call screen", ring);
            inst.removeMonitor(ringScreen);
            waitFor(new Check() { @Override public boolean ok() {
                return ring.getWindow().getDecorView().findViewWithTag("call_decline") != null; } }, 15000);
            settle(1000);
            shot(ring, "38_call_incoming");
            final View decline = ring.getWindow().getDecorView().findViewWithTag("call_decline");
            assertNotNull(decline);
            assertNotNull(ring.getWindow().getDecorView().findViewWithTag("call_accept"));
            inst.runOnMainSync(new Runnable() { @Override public void run() { decline.performClick(); } });
            assertEquals(com.fivecord.voice.Calls.State.IDLE, calls.state());
            waitFor(new Check() { @Override public boolean ok() { return server.callCalls.size() >= 2; } }, 10000);
            assertTrue(server.callCalls.get(1), server.callCalls.get(1).startsWith("/call/stop-ringing")
                    && server.callCalls.get(1).contains(ME));
            // Ringing a call that's already over isn't re-raised: CALL_DELETE clears the join offer.
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try { calls.onCall("CALL_DELETE", new JSONObject().put("channel_id", DM)); }
                catch (Exception e) { throw new RuntimeException(e); }
            }});
            assertFalse(calls.joinable(DM));
            settle(1500);
        } finally {
            if (calls.active()) inst.runOnMainSync(new Runnable() { @Override public void run() { calls.hangUp(); } });
            com.fivecord.voice.VoiceConnection.urlOverride = null;
            com.fivecord.voice.AudioIO.testToneHz = 0;
            voice.stop();
        }
    }

    /** Start a DM call against MockVoice and get to CONNECTED with Alice there. */
    private com.fivecord.voice.Calls connectCall(final String channel, final MockVoice voice, final String... others) throws Exception {
        final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            assertTrue(calls.start(channel));
            try {
                calls.onVoiceState(new JSONObject().put("user_id", ME).put("channel_id", channel).put("session_id", "vsess"));
                calls.onVoiceServer(new JSONObject().put("channel_id", channel).put("guild_id", JSONObject.NULL)
                        .put("token", "vtoken").put("endpoint", "127.0.0.1:" + voice.wsPort));
            } catch (Exception e) { throw new RuntimeException(e); }
        }});
        waitFor(new Check() { @Override public boolean ok() { return calls.state() == com.fivecord.voice.Calls.State.OUTGOING; } }, 30000);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            try {
                for (String o : others) calls.onVoiceState(new JSONObject().put("user_id", o).put("channel_id", channel).put("session_id", "x" + o));
            } catch (Exception e) { throw new RuntimeException(e); }
        }});
        assertEquals(com.fivecord.voice.Calls.State.CONNECTED, calls.state());
        return calls;
    }

    static void collectSwitches(View v, List<View> out) {
        if (v instanceof android.widget.CompoundButton) out.add(v);
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) collectSwitches(((android.view.ViewGroup) v).getChildAt(i), out);
    }

    static void collectTag(View v, String tag, List<View> out) {
        if (tag.equals(v.getTag())) out.add(v);
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) collectTag(((android.view.ViewGroup) v).getChildAt(i), tag, out);
    }

    /** 3.10: call messages in a DM are cards with the caller's picture, length, people and Join. */
    public void testCallCards() throws Exception {
        voiceTestSetup();
        server.callPage = true;
        final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
        try {
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try {
                    calls.onCall("CALL_CREATE", new JSONObject().put("channel_id", DM).put("ringing", new JSONArray())
                            .put("voice_states", new JSONArray().put(new JSONObject().put("user_id", ALICE))));
                } catch (Exception e) { throw new RuntimeException(e); }
            }});
            final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                    ChatActivity.intent(app, DM, null, "Alice").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(3000);
            final View root = chat.getWindow().getDecorView();
            final List<String> titles = new ArrayList<>(), texts = new ArrayList<>();
            final int[] joins = new int[1];
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                List<View> l = new ArrayList<>();
                collectTag(root, "call_card_title", l);
                for (View v : l) if (v.isShown()) titles.add(((TextView) v).getText().toString());
                l.clear();
                collectTag(root, "call_card_text", l);
                for (View v : l) texts.add(((TextView) v).getText().toString());
                l.clear();
                collectTag(root, "call_card_join", l);
                joins[0] = l.size();
            }});
            shot(chat, "48_call_cards");
            assertEquals("three call cards: " + titles, 3, titles.size());
            assertEquals("Call · 25 minutes", titles.get(0));
            assertEquals("Alice started a call that lasted 25 minutes", texts.get(0));
            assertEquals("Missed call", titles.get(1));
            assertEquals("You missed a call from Alice", texts.get(1));
            assertEquals("Ongoing call", titles.get(2));
            assertEquals("Join only on the ongoing call", 1, joins[0]);

            // Settings → Voice & Video: noise suppression is on by default and can be switched off.
            assertTrue(app.prefs.noiseSuppression());
            final Activity set = inst.startActivitySync(SettingsActivity.page(app, "voice").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(1500);
            shot(set, "48_settings_voice");
            final List<View> sw = new ArrayList<>();
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                collectSwitches(set.getWindow().getDecorView(), sw);
                ((android.widget.CompoundButton) sw.get(0)).toggle();
            }});
            settle(300);
            assertFalse("switched off from Settings", app.prefs.noiseSuppression());
            inst.runOnMainSync(new Runnable() { @Override public void run() { ((android.widget.CompoundButton) sw.get(0)).toggle(); } });
            assertTrue(app.prefs.noiseSuppression());
            set.finish();
        } finally {
            server.callPage = false;
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try { calls.onCall("CALL_DELETE", new JSONObject().put("channel_id", DM)); } catch (Exception e) { throw new RuntimeException(e); }
            }});
            voiceTestTeardown();
        }
    }

    // ---- 4.0: the finishing features ------------------------------------------------------

    static final String STAGE = "300000000000000091";

    private static EditText editByHint(View v, String hint) {
        if (v instanceof EditText && ((EditText) v).getHint() != null && hint.equals(((EditText) v).getHint().toString())) return (EditText) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) { EditText r = editByHint(g.getChildAt(i), hint); if (r != null) return r; }
        }
        return null;
    }

    private void tapText(final View root, final String text) throws InterruptedException {
        final View t = findTextContaining(root, text);
        assertNotNull("no \"" + text + "\"", t);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            View v = t;
            while (v != null && !v.isClickable()) v = v.getParent() instanceof View ? (View) v.getParent() : null;
            (v != null ? v : t).performClick();
        }});
        settle(800);
    }

    private void dialogOk() throws InterruptedException {
        settle(400);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            com.fivecord.ui.PageActivity.lastDialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        }});
        settle(600);
    }

    private String waitFin(final String needle) throws InterruptedException {
        waitFor(new Check() { @Override public boolean ok() { return server.finCall(needle) != null; } }, 20000);
        return server.finCall(needle);
    }

    /** The gateway voice state (op 4) sent that contains this, waiting for the gateway thread. */
    private String waitOp4(final String needle) throws InterruptedException {
        final String[] got = new String[1];
        waitFor(new Check() { @Override public boolean ok() {
            for (String l : com.fivecord.net.Gateway.testLog) if (l.startsWith("4 ") && l.contains(needle)) { got[0] = l; return true; }
            return false; } }, 10000);
        return got[0];
    }

    private void gw(final String event, final JSONObject d) {
        app.gateway.dispatchForTests(event, d);
        inst.waitForIdleSync();
    }

    /** A chooser that answers at once with this file, as if picked. */
    private Instrumentation.ActivityMonitor pickFile(File f) {
        android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_CHOOSER);
        return inst.addMonitor(filter, new Instrumentation.ActivityResult(Activity.RESULT_OK,
                new Intent().setData(android.net.Uri.fromFile(f))), true);
    }

    /**
     * 4.0: friend nicknames, mutual friends and servers, avatar decorations and profile effects,
     * server profiles, option autocomplete, user commands, attachment options, server voice, stages,
     * soundboard, quick reply, account pages with the "verify it's you" step, and QR login.
     */
    public void testFinish() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        server.finaleMode = true;
        server.mfaOn = false;
        server.harvested = false;
        trackActivities();
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            Store.ReadyData r = ready();
            Guild g = r.guilds.get(0);
            g.roles.get(GUILD).permissions |= Perms.CONNECT | Perms.SPEAK | Perms.USE_SOUNDBOARD | Perms.REQUEST_TO_SPEAK | Perms.CHANGE_NICKNAME;
            g.channels.add(ch(LOUNGE, Channel.GUILD_VOICE, "Lounge", 4, CAT));
            g.channels.add(ch(STAGE, Channel.GUILD_STAGE, "Town Hall", 5, CAT));
            g.stageTopics.put(STAGE, "Friday Q&A");
            app.store.applyReady(r);
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        File cache = app.getCacheDir();
        File[] old = cache.listFiles();
        for (int i = 0; old != null && i < old.length; i++) if (old[i].getName().startsWith("sound_")) //noinspection ResultOfMethodCallIgnored
            old[i].delete();
        File spec = new File(cache, "specs.txt");
        FileOutputStream fo = new FileOutputStream(spec);
        fo.write("Galaxy S4: 5in 1080p, Snapdragon 600, 2 GB".getBytes("UTF-8"));
        fo.close();
        File pic = new File(cache, "server-pic.png");
        fo = new FileOutputStream(pic);
        fo.write(server.png);
        fo.close();
        MockVoice voice = null;
        try {
            // ---- profile: decoration, effect, mutual friends and servers
            final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                    ChatActivity.intent(app, GENERAL, GUILD, "#general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2000);
            final User alice = app.store.relationship(ALICE).user;
            com.fivecord.ui.ProfileSheet.lastDialog = null;
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.show(chat, alice, GUILD); } });
            waitFin("GET alice profile");
            waitFin("deco /avatar-decoration-presets/a_5cdeco.png");
            waitFin("guild avatar /guilds/" + GUILD + "/users/" + ALICE + "/avatars/gav1.png");
            final View prof = com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView();
            waitFor(new Check() { @Override public boolean ok() {
                View d = prof.findViewWithTag("avatar_decoration"), e = prof.findViewWithTag("profile_effect");
                return d != null && d.getVisibility() == View.VISIBLE && ((android.widget.ImageView) d).getDrawable() != null
                        && e != null && e.getVisibility() == View.VISIBLE && ((android.widget.ImageView) e).getDrawable() != null; } }, 20000);
            final StringBuilder mut = new StringBuilder();
            inst.runOnMainSync(new Runnable() { @Override public void run() { collectText(prof.findViewWithTag("profile_mutuals"), mut); } });
            assertTrue(mut.toString(), mut.toString().contains("1 mutual server") && mut.toString().contains("Galaxy S4 Club"));
            assertTrue(mut.toString(), mut.toString().contains("1 mutual friend") && mut.toString().contains("bob"));
            settle(800);
            shotView(prof, "63_profile_extras");

            // ---- friend nickname (shows in DMs)
            inst.runOnMainSync(new Runnable() { @Override public void run() { prof.findViewWithTag("profile_more").performClick(); } });
            settle(1000);
            tapText(com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView(), "Friend nickname");
            dialogText("Ally");
            waitFor(new Check() { @Override public boolean ok() {
                for (String c : server.relCalls) if (c.startsWith("PATCH") && c.contains(ALICE) && c.contains("\"nickname\":\"Ally\"")) return true;
                return false; } }, 15000);
            waitFor(new Check() { @Override public boolean ok() { return "Ally".equals(app.store.channel(DM).title()); } }, 5000);

            // ---- user command from the profile ("Apps")
            inst.runOnMainSync(new Runnable() { @Override public void run() { prof.findViewWithTag("profile_more").performClick(); } });
            settle(1000);
            tapText(com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView(), "Apps");
            settle(1500);
            View appsSheet = com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView();
            shotView(appsSheet, "64_user_apps");
            tapText(appsSheet, "High five");
            waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"target_id\":\"" + ALICE + "\"") != null; } }, 20000);
            String uc = server.interaction("\"target_id\":\"" + ALICE + "\"");
            assertTrue(uc, uc.contains("\"name\":\"High five\"") && uc.contains("\"type\":2") && uc.contains("\"id\":\"710000000000000004\""));
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.lastDialog.dismiss(); } });

            // ---- slash option autocomplete
            final EditText input = (EditText) chat.findViewById(R.id.input);
            final ListView ac = (ListView) chat.findViewById(R.id.autocomplete);
            inst.runOnMainSync(new Runnable() { @Override public void run() { input.requestFocus(); input.setText("/pi"); input.setSelection(3); } });
            waitFor(new Check() { @Override public boolean ok() { return ac.getVisibility() == View.VISIBLE && findText(ac, "pick") != null; } }, 20000);
            inst.runOnMainSync(new Runnable() { @Override public void run() { ac.performItemClick(ac.getChildAt(0), 0, 0); } });
            settle(1000);
            final android.app.AlertDialog pick = com.fivecord.ui.Components.lastDialog;
            final View pickRoot = pick.getWindow().getDecorView();
            inst.runOnMainSync(new Runnable() { @Override public void run() { ((EditText) pickRoot.findViewWithTag("opt_phone")).setText("gal"); } });
            waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"focused\":true") != null; } }, 15000);
            String auto = server.interaction("\"focused\":true");
            JSONObject ap = new JSONObject(auto);
            assertEquals(4, ap.getInt("type"));
            assertTrue(auto, auto.contains("\"value\":\"gal\""));
            gw("APPLICATION_COMMAND_AUTOCOMPLETE_RESPONSE", new JSONObject().put("nonce", ap.getString("nonce"))
                    .put("choices", new JSONArray().put(new JSONObject().put("name", "Galaxy S4").put("value", "s4"))
                            .put(new JSONObject().put("name", "Galaxy S3").put("value", "s3"))));
            waitFor(new Check() { @Override public boolean ok() {
                return ((android.view.ViewGroup) pickRoot.findViewWithTag("suggest_phone")).getChildCount() == 2; } }, 10000);
            settle(500);
            shotView(pickRoot, "65_option_autocomplete");
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                ((android.view.ViewGroup) pickRoot.findViewWithTag("suggest_phone")).getChildAt(0).performClick(); } });
            settle(800);
            assertEquals("Galaxy S4", ((EditText) pickRoot.findViewWithTag("opt_phone")).getText().toString());
            inst.runOnMainSync(new Runnable() { @Override public void run() { pick.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); } });
            waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"value\":\"s4\"") != null; } }, 15000);
            String sent = server.interaction("\"value\":\"s4\"");
            assertEquals(2, new JSONObject(sent).getInt("type"));

            // ---- attachment option
            inst.runOnMainSync(new Runnable() { @Override public void run() { input.setText("/up"); input.setSelection(3); } });
            waitFor(new Check() { @Override public boolean ok() { return ac.getVisibility() == View.VISIBLE && findText(ac, "upload") != null; } }, 20000);
            inst.runOnMainSync(new Runnable() { @Override public void run() { ac.performItemClick(ac.getChildAt(0), 0, 0); } });
            settle(1000);
            final android.app.AlertDialog up = com.fivecord.ui.Components.lastDialog;
            final View upRoot = up.getWindow().getDecorView();
            Instrumentation.ActivityMonitor chooser = pickFile(spec);
            inst.runOnMainSync(new Runnable() { @Override public void run() { upRoot.findViewWithTag("opt_file").performClick(); } });
            waitFor(new Check() { @Override public boolean ok() { return findTextContaining(upRoot, "specs.txt") != null; } }, 15000);
            inst.removeMonitor(chooser);
            inst.runOnMainSync(new Runnable() { @Override public void run() { ((EditText) upRoot.findViewWithTag("opt_note")).setText("for the wiki"); } });
            settle(400);
            shotView(upRoot, "66_attachment_option");
            inst.runOnMainSync(new Runnable() { @Override public void run() { up.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); } });
            waitFor(new Check() { @Override public boolean ok() { return server.interaction("\"type\":11") != null; } }, 15000);
            JSONObject upd = new JSONObject(server.interaction("\"type\":11")).getJSONObject("data");
            assertEquals("specs.txt", upd.getJSONArray("attachments").getJSONObject(0).getString("filename"));
            assertEquals("specs.txt", server.uploadName);
            assertTrue(new String(server.uploadedFile, "UTF-8").startsWith("Galaxy S4"));
            inst.runOnMainSync(new Runnable() { @Override public void run() { input.setText(""); } });

            // ---- server profile
            final Activity ep = inst.startActivitySync(new Intent(app, com.fivecord.ui.EditProfileActivity.class)
                    .putExtra("guild_id", GUILD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final View epRoot = ep.getWindow().getDecorView();
            waitFor(new Check() { @Override public boolean ok() {
                final boolean[] ok = new boolean[1];
                inst.runOnMainSync(new Runnable() { @Override public void run() {
                    EditText p = editByHint(epRoot, "e.g. they/them");
                    ok[0] = p != null && p.getText().toString().equals("they/them"); } });
                return ok[0]; } }, 15000);
            chooser = pickFile(pic);
            click(ep, "server_avatar_change");
            settle(2500);
            inst.removeMonitor(chooser);
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                editByHint(epRoot, "Leave empty to use your display name").setText("S4 Fan");
                editByHint(epRoot, "Leave empty to use your main pronouns").setText("he/him");
                editByHint(epRoot, "Leave empty to use your main About me").setText("Server-only bio");
            }});
            settle(500);
            shot(ep, "67_server_profile");
            assertTrue(inst.invokeMenuActionSync(ep, 1, 0));
            String mem = waitFin("PATCH /guilds/" + GUILD + "/members/@me");
            assertTrue(mem, mem.contains("\"nick\":\"S4 Fan\"") && mem.contains("\"bio\":\"Server-only bio\"") && mem.contains("\"avatar\":\"data:image\\/jpeg;base64,"));
            String gp = waitFin("PATCH /guilds/" + GUILD + "/profile/@me");
            assertTrue(gp, gp.contains("\"pronouns\":\"he\\/him\""));
            assertNull("main profile untouched", server.finCall("PATCH /users/@me "));

            // ---- server voice channel
            assertTrue(com.fivecord.voice.VoiceNative.load());
            com.fivecord.voice.VoiceConnection.urlOverride = "ws://";
            com.fivecord.voice.AudioIO.testToneHz = 440;
            com.fivecord.net.Gateway.testLog = new java.util.concurrent.CopyOnWriteArrayList<>();
            voice = new MockVoice();
            voice.start();
            final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
            final boolean[] joined = new boolean[1];
            inst.runOnMainSync(new Runnable() { @Override public void run() { joined[0] = calls.joinChannel(app.store.channel(LOUNGE)); } });
            assertTrue(joined[0]);
            String op4 = waitOp4("\"channel_id\":\"" + LOUNGE + "\"");
            assertTrue(op4, op4.startsWith("4 ") && op4.contains("\"guild_id\":\"" + GUILD + "\""));
            gw("VOICE_STATE_UPDATE", new JSONObject().put("guild_id", GUILD).put("user_id", ME).put("channel_id", LOUNGE).put("session_id", "vsess"));
            gw("VOICE_STATE_UPDATE", new JSONObject().put("guild_id", GUILD).put("user_id", ALICE).put("channel_id", LOUNGE).put("session_id", "a"));
            gw("VOICE_SERVER_UPDATE", new JSONObject().put("guild_id", GUILD).put("token", "vtoken").put("endpoint", "127.0.0.1:" + voice.wsPort));
            final MockVoice v1 = voice;
            waitFor(new Check() { @Override public boolean ok() { return v1.identify != null && calls.state() == com.fivecord.voice.Calls.State.CONNECTED; } }, 30000);
            assertEquals(GUILD, voice.identify.getString("server_id"));
            assertTrue(calls.isGroup());
            assertEquals(Arrays.asList(ALICE), calls.participants());
            assertTrue(calls.bannerText(), calls.bannerText().startsWith("In voice in Lounge"));
            final Activity screen = inst.startActivitySync(new Intent(app, CallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitTag(screen, "call_soundboard");
            waitTag(screen, "tile_" + ALICE);
            settle(1000);
            shot(screen, "68_server_voice");

            // ---- soundboard: play one, hear someone else's
            com.fivecord.ui.BottomSheet.lastShown = null;
            com.fivecord.voice.Calls.soundsPlayed = 0;
            click(screen, "call_soundboard");
            waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.BottomSheet.lastShown != null; } }, 15000);
            settle(800);
            View sb = com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView();
            assertNotNull(findTextContaining(sb, "quack"));
            shotView(sb, "69_soundboard");
            tapText(sb, "Ding");
            String snd = waitFin("POST /channels/" + LOUNGE + "/send-soundboard-sound");
            assertTrue(snd, snd.contains("\"sound_id\":\"810000000000000001\"") && snd.contains("\"source_guild_id\":\"" + GUILD + "\""));
            waitFin("sound file /soundboard-sounds/810000000000000001");
            gw("VOICE_CHANNEL_EFFECT_SEND", new JSONObject().put("guild_id", GUILD).put("channel_id", LOUNGE).put("user_id", ALICE)
                    .put("sound_id", "1").put("sound_volume", 0.5));
            waitFin("sound file /soundboard-sounds/1");
            assertEquals("1", com.fivecord.voice.Calls.lastSoundPlayed);
            waitFor(new Check() { @Override public boolean ok() { return com.fivecord.voice.Calls.soundsPlayed >= 2; } }, 15000);

            // ---- stage: join as a listener, raise a hand, become a speaker
            inst.runOnMainSync(new Runnable() { @Override public void run() { joined[0] = calls.joinChannel(app.store.channel(STAGE)); } });
            assertTrue(joined[0]);
            waitOp4("\"channel_id\":\"" + STAGE + "\"");
            gw("VOICE_STATE_UPDATE", new JSONObject().put("guild_id", GUILD).put("user_id", ME).put("channel_id", STAGE).put("session_id", "vsess").put("suppress", true));
            gw("VOICE_STATE_UPDATE", new JSONObject().put("guild_id", GUILD).put("user_id", ALICE).put("channel_id", STAGE).put("session_id", "a").put("suppress", false));
            gw("VOICE_STATE_UPDATE", new JSONObject().put("guild_id", GUILD).put("user_id", BOB).put("channel_id", STAGE).put("session_id", "b").put("suppress", true)
                    .put("request_to_speak_timestamp", "2026-12-12T10:00:00.000Z"));
            gw("VOICE_SERVER_UPDATE", new JSONObject().put("guild_id", GUILD).put("token", "vtoken2").put("endpoint", "127.0.0.1:" + voice.wsPort));
            waitFor(new Check() { @Override public boolean ok() { return calls.state() == com.fivecord.voice.Calls.State.CONNECTED && STAGE.equals(calls.channelId()); } }, 30000);
            assertTrue(calls.isStage());
            assertTrue(calls.suppressed());
            assertTrue("listeners can't talk", calls.muted() || calls.suppressed());
            assertEquals(Arrays.asList(ALICE), calls.participants());
            assertEquals(Arrays.asList(BOB), calls.audience());
            assertTrue(calls.bannerText(), calls.bannerText().startsWith("On stage in Town Hall"));
            final Activity stageScreen = topActivity() instanceof CallActivity ? topActivity() : screen;
            click(stageScreen, "stage_hand");
            String hand = waitFin("PATCH /guilds/" + GUILD + "/voice-states/@me");
            assertTrue(hand, hand.contains("\"request_to_speak_timestamp\":\"20"));
            assertTrue(calls.handRaised());
            waitFor(new Check() { @Override public boolean ok() {
                View h = stageScreen.getWindow().getDecorView().findViewWithTag("stage_hand");
                return h instanceof TextView && ((TextView) h).getText().toString().equals("Lower hand"); } }, 5000);
            settle(800);
            shot(stageScreen, "70_stage");
            gw("VOICE_STATE_UPDATE", new JSONObject().put("guild_id", GUILD).put("user_id", ME).put("channel_id", STAGE).put("session_id", "vsess").put("suppress", false));
            assertFalse(calls.suppressed());
            assertFalse(calls.handRaised());
            waitTag(stageScreen, "stage_audience");
            gw("STAGE_INSTANCE_UPDATE", new JSONObject().put("guild_id", GUILD).put("channel_id", STAGE).put("topic", "Galaxy S4 at 13"));
            waitFor(new Check() { @Override public boolean ok() { return "Galaxy S4 at 13".equals(app.store.guild(GUILD).stageTopics.get(STAGE)); } }, 5000);
            inst.runOnMainSync(new Runnable() { @Override public void run() { calls.hangUp(); } });
            String leave = waitOp4("\"channel_id\":null");
            assertTrue(leave, leave.contains("\"guild_id\":\"" + GUILD + "\""));
            settle(1000);

            // ---- reply from a notification (Android 5/6 popup, and the Android 7+ inline reply)
            server.posted = null;
            final Activity qr = inst.startActivitySync(new Intent(app, com.fivecord.ui.QuickReplyActivity.class)
                    .putExtra(com.fivecord.service.NotifyActions.EXTRA_CHANNEL, DM)
                    .putExtra(com.fivecord.ui.QuickReplyActivity.EXTRA_TITLE, "Ally").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                ((EditText) qr.getWindow().getDecorView().findViewWithTag("quick_reply_input")).setText("on my way");
            }});
            settle(500);
            shot(qr, "71_quick_reply");
            click(qr, "quick_reply_send");
            waitFor(new Check() { @Override public boolean ok() { return server.posted != null && server.posted.contains("on my way"); } }, 15000);
            waitFor(new Check() { @Override public boolean ok() { return qr.isFinishing() || qr.isDestroyed(); } }, 10000);
            server.posted = null;
            Intent ri = new Intent(app, com.fivecord.service.NotifyActions.class).setAction(com.fivecord.service.NotifyActions.ACTION_REPLY)
                    .putExtra(com.fivecord.service.NotifyActions.EXTRA_CHANNEL, DM);
            android.os.Bundle res = new android.os.Bundle();
            res.putCharSequence(com.fivecord.service.NotifyActions.KEY_TEXT, "typed in the shade");
            android.app.RemoteInput.addResultsToIntent(new android.app.RemoteInput[]{
                    new android.app.RemoteInput.Builder(com.fivecord.service.NotifyActions.KEY_TEXT).build()}, ri, res);
            app.sendBroadcast(ri);
            waitFor(new Check() { @Override public boolean ok() { return server.posted != null && server.posted.contains("typed in the shade"); } }, 15000);

            // ---- account: password change with "verify it's you"; the token Discord sends back replaces ours
            final Activity acct = page(com.fivecord.ui.AccountActivity.class, "home", null);
            assertTrue(text(acct, "acct_email"), text(acct, "acct_email").contains("m•••••@example.com"));
            waitTag(acct, "acct_mfa_on");
            settle(500);
            shot(acct, "72_account");
            click(acct, "acct_password");
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                View d = com.fivecord.ui.PageActivity.lastDialog.getWindow().getDecorView();
                ((EditText) d.findViewWithTag("pw_current")).setText("hunter22");
                ((EditText) d.findViewWithTag("pw_new")).setText("correct horse battery");
                ((EditText) d.findViewWithTag("pw_again")).setText("correct horse battery");
            }});
            final android.app.AlertDialog pwDialog = com.fivecord.ui.PageActivity.lastDialog;
            dialogOk();
            waitFin("PATCH /users/@me mfa=null");
            waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.PageActivity.lastDialog != pwDialog; } }, 10000);
            settle(500);
            shotView(com.fivecord.ui.PageActivity.lastDialog.getWindow().getDecorView(), "73_verify_methods");
            dialogItem(1);      // authenticator, password, backup code
            dialogText("hunter22");
            String fin = waitFin("POST /mfa/finish");
            assertTrue(fin, fin.contains("\"mfa_type\":\"password\"") && fin.contains("\"ticket\":\"sudo-ticket\""));
            String retried = waitFin("PATCH /users/@me mfa=sudo-token-1");
            assertTrue(retried, retried.contains("\"new_password\":\"correct horse battery\""));
            waitFor(new Check() { @Override public boolean ok() { return "token-after-password".equals(app.prefs.token()); } }, 10000);
            assertTrue("still logged in after the 401 asking to verify", app.prefs.token() != null);

            // ---- two-factor on: key + QR, code and password; backup codes shown
            click(acct, "acct_mfa_on");
            final View mfa = com.fivecord.ui.PageActivity.lastDialog.getWindow().getDecorView();
            assertNotNull(((android.widget.ImageView) mfa.findViewWithTag("mfa_qr")).getDrawable());
            final String key = ((TextView) mfa.findViewWithTag("mfa_key")).getText().toString().replace(" ", "");
            assertEquals(16, key.length());
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                ((EditText) mfa.findViewWithTag("mfa_code")).setText("123 456");
                ((EditText) mfa.findViewWithTag("mfa_password")).setText("correct horse battery");
            }});
            settle(400);
            shotView(mfa, "74_mfa_setup");
            final android.app.AlertDialog mfaDialog = com.fivecord.ui.PageActivity.lastDialog;
            dialogOk();
            String en = waitFin("POST totp/enable");
            assertTrue(en, en.contains("\"secret\":\"" + key + "\"") && en.contains("\"code\":\"123456\""));
            waitFor(new Check() { @Override public boolean ok() { return "token-after-mfa".equals(app.prefs.token()); } }, 10000);
            waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.PageActivity.lastDialog != mfaDialog; } }, 10000);
            settle(800);
            final StringBuilder codes = new StringBuilder();
            inst.runOnMainSync(new Runnable() { @Override public void run() { collectText(com.fivecord.ui.PageActivity.lastDialog.getWindow().getDecorView(), codes); } });
            assertTrue(codes.toString(), codes.toString().contains("abcd-1234") && codes.toString().contains("(used) efgh-5678"));
            shotView(com.fivecord.ui.PageActivity.lastDialog.getWindow().getDecorView(), "75_backup_codes");
            dialogOk();
            waitTag(acct, "acct_mfa_off");
            acct.finish();

            // ---- connections
            final Activity conn = page(com.fivecord.ui.AccountActivity.class, "connections", null);
            waitTag(conn, "conn_visible_spotify");
            settle(500);
            shot(conn, "76_connections");
            click(conn, "conn_visible_github");
            String cv = waitFin("PATCH /users/@me/connections/github/1");
            assertTrue(cv, cv.contains("\"visibility\":0"));
            click(conn, "conn_remove_spotify");
            dialogOk();
            waitFin("DELETE /users/@me/connections/spotify/sp1");
            conn.finish();

            // ---- authorized apps
            final Activity apps = page(com.fivecord.ui.AccountActivity.class, "apps", null);
            assertTrue(text(apps, "app_880000000000000001"), text(apps, "app_880000000000000001").contains("see your servers"));
            click(apps, "app_880000000000000001");
            dialogOk();
            waitFin("DELETE /oauth2/tokens/880000000000000001");
            apps.finish();

            // ---- devices
            final Activity dev = page(com.fivecord.ui.AccountActivity.class, "devices", null);
            assertTrue(text(dev, "session_hashA"), text(dev, "session_hashA").contains("Chrome on Windows") && text(dev, "session_hashA").contains("Madrid"));
            settle(500);
            shot(dev, "77_devices");
            click(dev, "sessions_logout_all");
            dialogOk();
            String lo = waitFin("POST /auth/sessions/logout");
            assertTrue(lo, lo.contains("hashA") && lo.contains("hashB"));
            dev.finish();

            // ---- data & privacy
            final Activity priv = page(com.fivecord.ui.AccountActivity.class, "privacy", null);
            waitTag(priv, "consent_personalization");
            waitFor(new Check() { @Override public boolean ok() {
                try { return text(priv, "harvest_status").contains("haven't asked"); } catch (InterruptedException e) { return false; } } }, 10000);
            click(priv, "consent_personalization");
            String cs = waitFin("POST consent");
            assertTrue(cs, cs.contains("\"grant\":[\"personalization\"]"));
            click(priv, "harvest_request");
            dialogOk();
            waitFin("POST harvest");
            waitFor(new Check() { @Override public boolean ok() {
                try { return text(priv, "harvest_status").startsWith("You asked for your data"); } catch (InterruptedException e) { return false; } } }, 10000);
            settle(500);
            shot(priv, "78_privacy");
            priv.finish();

        } finally {
            final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
            if (calls.active()) inst.runOnMainSync(new Runnable() { @Override public void run() { calls.hangUp(); } });
            com.fivecord.voice.VoiceConnection.urlOverride = null;
            com.fivecord.voice.AudioIO.testToneHz = 0;
            com.fivecord.net.Gateway.testLog = null;
            if (voice != null) voice.stop();
            server.finaleMode = false;
        }
    }

    /** 4.0: log in by scanning a QR code with a phone that's already logged in (remote auth). */
    /** X: on Android 12+ 5Cord suggests 12Cord, downloads it with the update checks, and stops asking when told. */
    public void testGet12Cord() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        app.prefs.setLastSeenVersion(com.fivecord.BuildConfig.VERSION_NAME);
        android.content.SharedPreferences sp = app.getSharedPreferences("fivecord", android.content.Context.MODE_PRIVATE);
        sp.edit().remove("twelve_never").remove("twelve_last").commit();
        server.finaleMode = true;
        // the "12Cord" APK here is the test APK: the right checks must turn it down (wrong package)
        java.io.InputStream tin = new java.io.FileInputStream(inst.getContext().getPackageCodePath());
        java.io.ByteArrayOutputStream tbo = new java.io.ByteArrayOutputStream();
        byte[] tbuf = new byte[65536];
        for (int n; (n = tin.read(tbuf)) > 0; ) tbo.write(tbuf, 0, n);
        tin.close();
        server.twelveApk = tbo.toByteArray();
        com.fivecord.update.Updater.lastError = null;
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        StringBuilder hx = new StringBuilder();
        for (byte x : md.digest(server.twelveApk)) hx.append(String.format("%02x", x));
        server.twelveSha = hx.toString();
        com.fivecord.update.Get12Cord.updateUrl = "http://127.0.0.1:" + server.port + "/12cord/update.json";
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        try {
            // Android 5: no suggestion
            com.fivecord.update.Get12Cord.sdkForTests = 21;
            com.fivecord.update.Get12Cord.lastDialog = null;
            MainActivity main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2000);
            assertNull("no prompt on Android 5", com.fivecord.update.Get12Cord.lastDialog);
            main.finish();
            settle(1000);

            // Android 12: suggested once
            com.fivecord.update.Get12Cord.sdkForTests = 31;
            main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2000);
            final android.app.AlertDialog d = com.fivecord.update.Get12Cord.lastDialog;
            assertNotNull("prompt on Android 12", d);
            assertTrue(d.isShowing());
            shot(main, "80_get_12cord");
            final String[] btn = new String[1];
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                btn[0] = d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).getText().toString();
            }});
            assertEquals("Download 12Cord", btn[0]);

            // Download: fetched from the page, checksum OK, then refused for being another app's APK
            inst.runOnMainSync(new Runnable() { @Override public void run() { d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(); } });
            waitFin("12cord apk");
            waitFor(new Check() { @Override public boolean ok() { return com.fivecord.update.Updater.lastError != null; } }, 60000);
            assertTrue(com.fivecord.update.Updater.lastError, com.fivecord.update.Updater.lastError.contains("different app (com.fivecord.test)"));
            settle(500);
            shot(main, "80b_12cord_checked");
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            main.finish();
            settle(1000);

            // not again right away; and "Don't ask again" sticks
            com.fivecord.update.Get12Cord.lastDialog = null;
            main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2000);
            assertNull("not every launch", com.fivecord.update.Get12Cord.lastDialog);
            main.finish();
            sp.edit().remove("twelve_last").commit();
            main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2000);
            final android.app.AlertDialog d2 = com.fivecord.update.Get12Cord.lastDialog;
            assertNotNull(d2);
            inst.runOnMainSync(new Runnable() { @Override public void run() { d2.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick(); } });
            assertTrue(sp.getBoolean("twelve_never", false));
            main.finish();
            sp.edit().remove("twelve_last").commit();
            com.fivecord.update.Get12Cord.lastDialog = null;
            main = (MainActivity) inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2000);
            assertNull("never again", com.fivecord.update.Get12Cord.lastDialog);
            main.finish();

            // still in About
            final Activity about = inst.startActivitySync(SettingsActivity.page(app, "about").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(1500);
            assertNotNull(about.getWindow().getDecorView().findViewWithTag("about_12cord"));
            assertNotNull(findTextContaining(about.getWindow().getDecorView(), "final 5Cord with new features"));
            shot(about, "81_about_x");
            about.finish();
        } finally {
            com.fivecord.update.Get12Cord.sdkForTests = 0;
            com.fivecord.update.Get12Cord.updateUrl = com.fivecord.update.Get12Cord.PAGE + "update.json";
            server.finaleMode = false;
            sp.edit().remove("twelve_never").remove("twelve_last").commit();
        }
    }

    public void testQrLogin() throws Exception {
        app.prefs.setToken(null);
        app.api.setToken(null);
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        server.finaleMode = true;
        MockRemoteAuth ra = null;
        try {
            // ---- QR login
            ra = new MockRemoteAuth();
            ra.start();
            com.fivecord.ui.QrLoginActivity.testUrl = "ws://127.0.0.1:" + ra.port;
            com.fivecord.ui.QrLoginActivity.lastLink = null;
            final Activity qrl = inst.startActivitySync(new Intent(app, com.fivecord.ui.QrLoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final MockRemoteAuth fra = ra;
            waitFor(new Check() { @Override public boolean ok() { return fra.proofOk && com.fivecord.ui.QrLoginActivity.lastLink != null; } }, 300000);
            assertEquals("https://discord.com/ra/fp-test-123", com.fivecord.ui.QrLoginActivity.lastLink);
            assertEquals("https://discord.com", ra.origin);
            waitFor(new Check() { @Override public boolean ok() {
                View q = qrl.getWindow().getDecorView().findViewWithTag("qr_code");
                return q != null && ((android.widget.ImageView) q).getDrawable() != null; } }, 10000);
            settle(500);
            shot(qrl, "79_qr_login");
            ra.approve();
            String ticket = waitFin("POST remote-auth/login");
            assertTrue(ticket, ticket.contains("qr-ticket-1"));
            waitFor(new Check() { @Override public boolean ok() { return "qr-token-abc".equals(app.prefs.token()); } }, 20000);
            settle(1500);
        } finally {
            com.fivecord.ui.QrLoginActivity.testUrl = null;
            if (ra != null) ra.stop();
            server.finaleMode = false;
        }
    }

    // ---- 3.11: servers and channels -------------------------------------------------------

    static final String ROLE_ADMIN = "200000000000000098", LOUNGE = "300000000000000090";

    private Activity page(Class<?> cls, String page, String id) {
        return inst.startActivitySync(new Intent(app, cls).putExtra("page", page).putExtra("guild", GUILD).putExtra("id", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private View waitTag(final Activity a, final String tag) throws InterruptedException {
        final View[] v = new View[1];
        waitFor(new Check() { @Override public boolean ok() {
            inst.runOnMainSync(new Runnable() { @Override public void run() { v[0] = a.getWindow().getDecorView().findViewWithTag(tag); } });
            return v[0] != null;
        }}, 15000);
        return v[0];
    }

    private void click(final Activity a, final String tag) throws InterruptedException {
        final View v = waitTag(a, tag);
        inst.runOnMainSync(new Runnable() { @Override public void run() { v.performClick(); } });
        settle(500);
    }

    private String waitCall(final String needle) throws InterruptedException {
        waitFor(new Check() { @Override public boolean ok() { return server.srvCall(needle) != null; } }, 15000);
        return server.srvCall(needle);
    }

    /** Pick row i of the last page dialog's list. */
    private void dialogItem(final int i) throws InterruptedException {
        settle(400);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            ListView l = com.fivecord.ui.PageActivity.lastDialog.getListView();
            l.performItemClick(l.getChildAt(i), i, i);
        }});
        settle(500);
    }

    /** Type into the last page dialog's text box and press its main button. */
    private void dialogText(final String text) throws InterruptedException {
        settle(400);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            android.app.AlertDialog d = com.fivecord.ui.PageActivity.lastDialog;
            List<EditText> edits = new ArrayList<>();
            collectEdits(d.getWindow().getDecorView(), edits);
            if (text != null) edits.get(0).setText(text);
            d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        }});
        settle(500);
    }

    private String text(Activity a, String tag) throws InterruptedException {
        View v = waitTag(a, tag);
        if (v instanceof TextView) return ((TextView) v).getText().toString();
        StringBuilder sb = new StringBuilder();
        collectText(v, sb);
        return sb.toString();
    }

    private static void collectText(View v, StringBuilder sb) {
        if (v instanceof TextView) sb.append(((TextView) v).getText()).append('\n');
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) collectText(((android.view.ViewGroup) v).getChildAt(i), sb);
    }

    /** 3.11: notification settings, server info and boosts, events, onboarding, channel browser, Discover,
     *  server settings, moderation from a profile, audit log and AutoMod. */
    public void testServers() throws Exception {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        server.adminMode = true;
        trackActivities();
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            Store.ReadyData r = ready();
            Guild g = r.guilds.get(0);
            Role admin = new Role(); admin.id = ROLE_ADMIN; admin.name = "Admins"; admin.color = 0xE91E63; admin.position = 2;
            admin.hoist = true; admin.permissions = Perms.ADMINISTRATOR;
            g.roles.put(admin.id, admin);
            g.myRoles.add(ROLE_ADMIN);
            g.premiumTier = 1; g.boostCount = 5; g.description = "Everything about the Samsung Galaxy S4.";
            g.features.add("COMMUNITY"); g.features.add("GUILD_ONBOARDING"); g.features.add("ANIMATED_ICON");
            g.verificationLevel = 1;
            g.channels.add(ch(LOUNGE, Channel.GUILD_VOICE, "Lounge", 4, CAT));
            app.store.applyReady(r);
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        try {
            // ---- notification settings
            final Activity notify = page(com.fivecord.ui.ServerActivity.class, "notify", null);
            settle(1000);
            shot(notify, "49_server_notify");
            click(notify, "notify_level_0");
            String c = waitCall("\"message_notifications\":0");
            assertTrue(c, c.startsWith("PATCH /users/@me/guilds/" + GUILD + "/settings"));
            waitFor(new Check() { @Override public boolean ok() { return app.store.notifySettings(GUILD).level == 0; } }, 5000);
            click(notify, "switch:Suppress @everyone and @here");
            waitCall("\"suppress_everyone\":true");
            // a channel override: #random → Nothing
            click(notify, "override_add");
            int idx = -1, k = 0;
            for (Channel ch : app.store.channelRows(app.store.guild(GUILD))) { if (ch.id.equals(RANDOM)) idx = k; k++; }
            dialogItem(idx);
            dialogItem(3);
            c = waitCall("\"channel_overrides\":{\"" + RANDOM + "\"");
            assertTrue(c, c.contains("\"message_notifications\":2"));
            waitFor(new Check() { @Override public boolean ok() {
                return app.store.notifyLevel(app.store.channel(RANDOM)) == com.fivecord.model.NotifySettings.NOTHING; } }, 5000);
            assertEquals(com.fivecord.model.NotifySettings.ALL, app.store.notifyLevel(app.store.channel(GENERAL)));
            assertTrue(text(notify, "override_" + RANDOM).contains("Nothing"));
            shot(notify, "49_server_notify_override");
            notify.finish();

            // ---- server info and boosts
            final Activity info = page(com.fivecord.ui.ServerActivity.class, "info", null);
            settle(1000);
            String boost = text(info, "info_boost");
            assertTrue(boost, boost.contains("Level 1") && boost.contains("5 boosts"));
            assertNotNull(waitTag(info, "info_onboarding"));
            assertNotNull(waitTag(info, "info_admin"));
            shot(info, "50_server_info");
            info.finish();

            // ---- events: live first, my interest shown, RSVP
            final Activity ev = page(com.fivecord.ui.ServerActivity.class, "events", null);
            waitTag(ev, "event_900000000000000001");
            settle(500);
            assertEquals("Interested", text(ev, "event_rsvp_900000000000000002"));
            assertEquals("Mark interested", text(ev, "event_rsvp_900000000000000001"));
            assertNotNull("Join on the live voice event", waitTag(ev, "event_join_900000000000000002"));
            shot(ev, "51_server_events");
            click(ev, "event_rsvp_900000000000000001");
            waitCall("PUT /guilds/" + GUILD + "/scheduled-events/900000000000000001/users/@me");
            settle(300);
            assertEquals("Interested", text(ev, "event_rsvp_900000000000000001"));
            click(ev, "event_rsvp_900000000000000002");
            waitCall("DELETE /guilds/" + GUILD + "/scheduled-events/900000000000000002/users/@me");
            ev.finish();

            // ---- onboarding: single-select replaces, multi-select toggles
            final Activity ob = page(com.fivecord.ui.ServerActivity.class, "onboarding", null);
            waitTag(ob, "option_920000000000000001");
            click(ob, "option_920000000000000002");
            click(ob, "option_920000000000000001");
            click(ob, "option_920000000000000003");
            click(ob, "option_920000000000000004");
            click(ob, "option_920000000000000004");
            shot(ob, "52_server_onboarding");
            click(ob, "onboarding_save");
            c = waitCall("POST /guilds/" + GUILD + "/onboarding-responses");
            JSONObject ans = new JSONObject(c.substring(c.indexOf('{')));
            String picked = ans.getJSONArray("onboarding_responses").toString();
            assertTrue(picked, picked.contains("920000000000000001") && picked.contains("920000000000000003"));
            assertFalse(picked, picked.contains("920000000000000002") || picked.contains("920000000000000004"));
            assertEquals(2, ans.getJSONObject("onboarding_prompts_seen").length());

            // ---- channel browser: switch to "only followed", follow #random
            final Activity br = page(com.fivecord.ui.ServerActivity.class, "browse", null);
            settle(800);
            click(br, "switch:Show all channels");
            waitCall("\"flags\":16384");
            waitFor(new Check() { @Override public boolean ok() {
                return com.fivecord.ui.ServerActivity.class != null && (app.store.notifySettings(GUILD).flags & (1 << 14)) != 0; } }, 5000);
            settle(800);
            click(br, "browse_" + RANDOM);
            c = waitCall("\"flags\":4096");
            assertTrue(c, c.contains(RANDOM));
            waitFor(new Check() { @Override public boolean ok() {
                Integer f = app.store.notifySettings(GUILD).channelFlags.get(RANDOM);
                return f != null && (f & 4096) != 0; } }, 5000);
            settle(600);
            shot(br, "53_server_browse");
            br.finish();

            // ---- Discover: featured, more, search, join
            final Activity disc = page(com.fivecord.ui.ServerActivity.class, "discover", null);
            waitTag(disc, "discover_200000000000000060");
            settle(800);
            assertEquals("Show more", text(disc, "discover_more"));
            final View row0 = waitTag(disc, "discover_200000000000000060");
            android.util.Log.i("5Cord/Test", "discover row " + row0.getWidth() + "x" + row0.getHeight() + " shown=" + row0.isShown()
                    + " y=" + row0.getTop() + " layout=" + row0.isLayoutRequested());
            assertTrue("row laid out", row0.getHeight() > 0);
            shot(disc, "54_discover");
            click(disc, "discover_more");
            waitTag(disc, "discover_200000000000000064");
            final EditText q = (EditText) waitTag(disc, "discover_search");
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                q.setText("retro");
                q.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            }});
            waitCall("/discoverable-guilds/search?query=retro");
            waitTag(disc, "discover_200000000000000005");
            settle(800);
            shot(disc, "54_discover_search");
            click(disc, "discover_200000000000000005");
            settle(300);
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                com.fivecord.ui.PageActivity.lastDialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            }});
            waitCall("PUT /guilds/200000000000000005/members/@me?lurker=false");
            waitFor(new Check() { @Override public boolean ok() { return topActivity() instanceof MainActivity; } }, 10000);
            assertTrue("Discover closed after joining", disc.isFinishing());
            topActivity().finish();
            settle(1000);

            // ---- server settings
            final Activity home = page(com.fivecord.ui.AdminActivity.class, "home", null);
            for (String t : new String[]{ "admin_overview", "admin_channels", "admin_roles", "admin_bans", "admin_audit" }) assertNotNull(t, waitTag(home, t));
            shot(home, "55_admin_home");
            home.finish();
            final Activity ov = page(com.fivecord.ui.AdminActivity.class, "overview", null);
            click(ov, "overview_name");
            dialogText("Galaxy S4 Fans");
            c = waitCall("PATCH /guilds/" + GUILD + " ");
            assertTrue(c, c.contains("\"name\":\"Galaxy S4 Fans\""));
            shot(ov, "56_admin_overview");
            ov.finish();
            // channels: create a text channel
            final Activity chs = page(com.fivecord.ui.AdminActivity.class, "channels", null);
            assertNotNull(waitTag(chs, "channel_" + SECRET));   // hidden channels are listed too
            click(chs, "channels_create");
            dialogItem(0);
            dialogText("Off Topic");
            c = waitCall("POST /guilds/" + GUILD + "/channels");
            assertTrue(c, c.contains("\"name\":\"off-topic\"") && c.contains("\"type\":0"));
            shot(chs, "57_admin_channels");
            chs.finish();
            // channel: slowmode
            final Activity one = page(com.fivecord.ui.AdminActivity.class, "channel", GENERAL);
            click(one, "switch:Age-restricted channel");
            c = waitCall("PATCH /channels/" + GENERAL);
            assertTrue(c, c.contains("\"nsfw\":true"));
            one.finish();
            // roles: hierarchy decides what I can edit
            final Activity roles = page(com.fivecord.ui.AdminActivity.class, "roles", null);
            assertEquals(1f, waitTag(roles, "role_" + ROLE_MOD).getAlpha());
            assertTrue(waitTag(roles, "role_" + ROLE_ADMIN).getAlpha() < 1f);
            shot(roles, "58_admin_roles");
            roles.finish();
            final Activity role = page(com.fivecord.ui.AdminActivity.class, "role", ROLE_MOD);
            click(role, "switch:Kick members");
            c = waitCall("PATCH /guilds/" + GUILD + "/roles/" + ROLE_MOD);
            assertTrue(c, c.contains("\"permissions\":\"2\""));
            shot(role, "59_admin_role");
            role.finish();
            // bans: lift one
            final Activity bans = page(com.fivecord.ui.AdminActivity.class, "bans", null);
            click(bans, "ban_" + DAVE);
            dialogText(null);
            waitCall("DELETE /guilds/" + GUILD + "/bans/" + DAVE);
            bans.finish();
            // audit log
            final Activity audit = page(com.fivecord.ui.AdminActivity.class, "audit", null);
            String ban = text(audit, "audit_930000000000000005");
            assertTrue(ban, ban.contains("Alice banned dave") && ban.contains("Reason: spam links"));
            String to = text(audit, "audit_930000000000000004");
            assertTrue(to, to.toLowerCase().contains("time"));
            assertNotNull(waitTag(audit, "audit_930000000000000001"));
            shot(audit, "60_audit_log");
            click(audit, "audit_filter");
            dialogItem(2);   // Bans
            waitCall("action_type=22");
            audit.finish();

            // ---- moderation from a profile (Bob is below my Admins role; Alice owns the server)
            final Activity host = page(com.fivecord.ui.ServerActivity.class, "info", null);
            settle(800);
            final User bob = new User(); bob.id = BOB; bob.username = "bob";
            com.fivecord.ui.ProfileSheet.lastDialog = null;
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.show(host, bob, GUILD); } });
            waitFor(new Check() { @Override public boolean ok() { return com.fivecord.ui.ProfileSheet.lastDialog != null; } }, 10000);
            settle(2000);
            final View prof = com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView();
            inst.runOnMainSync(new Runnable() { @Override public void run() { prof.findViewWithTag("profile_more").performClick(); } });
            settle(800);
            final View more = com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView();
            assertNotNull(findText(more, "Timeout"));
            assertNotNull(findText(more, "Kick"));
            assertNotNull(findText(more, "Ban"));
            shotView(more, "61_profile_moderation");
            clickText(more, "Kick");
            settle(500);
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                ((EditText) com.fivecord.ui.PageActivity.lastDialog.getWindow().getDecorView().findViewWithTag("mod_reason")).setText("being rude");
                com.fivecord.ui.PageActivity.lastDialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            }});
            c = waitCall("DELETE /guilds/" + GUILD + "/members/" + BOB);
            assertTrue(c, c.endsWith("reason=being rude"));
            // timeout for 5 minutes
            inst.runOnMainSync(new Runnable() { @Override public void run() { prof.findViewWithTag("profile_more").performClick(); } });
            settle(800);
            clickText(com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView(), "Timeout");
            dialogItem(1);
            dialogText(null);
            c = waitCall("PATCH /guilds/" + GUILD + "/members/" + BOB);
            assertTrue(c, c.contains("communication_disabled_until") && !c.contains("null"));
            // ban, deleting a day of messages
            inst.runOnMainSync(new Runnable() { @Override public void run() { prof.findViewWithTag("profile_more").performClick(); } });
            settle(800);
            clickText(com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView(), "Ban");
            settle(500);
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                List<View> boxes = new ArrayList<>();
                collectSwitches(com.fivecord.ui.PageActivity.lastDialog.getWindow().getDecorView(), boxes);
                ((android.widget.CompoundButton) boxes.get(0)).setChecked(true);
                com.fivecord.ui.PageActivity.lastDialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            }});
            c = waitCall("PUT /guilds/" + GUILD + "/bans/" + BOB);
            assertTrue(c, c.contains("\"delete_message_seconds\":86400"));
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.lastDialog.dismiss(); } });
            // the owner can't be moderated
            final User alice = new User(); alice.id = ALICE; alice.username = "alice";
            inst.runOnMainSync(new Runnable() { @Override public void run() { com.fivecord.ui.ProfileSheet.show(host, alice, GUILD); } });
            settle(2000);
            final View prof2 = com.fivecord.ui.ProfileSheet.lastDialog.getWindow().getDecorView();
            inst.runOnMainSync(new Runnable() { @Override public void run() { prof2.findViewWithTag("profile_more").performClick(); } });
            settle(800);
            assertNull(findText(com.fivecord.ui.BottomSheet.lastShown.getWindow().getDecorView(), "Kick"));
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                com.fivecord.ui.BottomSheet.lastShown.dismiss();
                com.fivecord.ui.ProfileSheet.lastDialog.dismiss();
            }});
            host.finish();

            // ---- AutoMod: an alert card in the log channel, and a blocked message of my own
            server.autoModPage = true;
            final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                    ChatActivity.intent(app, GENERAL, GUILD, "general").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            View card = waitTag(chat, "automod_card");
            settle(1000);
            String cardText = text(chat, "automod_card");
            assertTrue(cardText, cardText.contains("No spam links") && cardText.contains("spam.example"));
            final EditText input = (EditText) chat.findViewById(R.id.input);
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                input.setText("this has a badword in it");
                chat.findViewById(R.id.send).performClick();
            }});
            waitCall("POST /channels/" + GENERAL + "/messages");
            waitFor(new Check() { @Override public boolean ok() {
                final View[] v = new View[1];
                inst.runOnMainSync(new Runnable() { @Override public void run() {
                    v[0] = findTextContaining(chat.getWindow().getDecorView(), "blocked by this server's AutoMod"); } });
                return v[0] != null;
            }}, 10000);
            assertEquals("this has a badword in it", input.getText().toString());
            shot(chat, "62_automod");
            chat.finish();
        } finally {
            server.adminMode = false;
            server.autoModPage = false;
        }
    }

    private void voiceTestSetup() {
        app.prefs.setToken("test-token");
        app.api.setToken("test-token");
        app.prefs.setNotificationsEnabled(false);
        app.prefs.setAutoUpdateCheck(false);
        inst.runOnMainSync(new Runnable() { @Override public void run() {
            app.store.applyReady(ready());
            app.store.setState(Store.ConnState.CONNECTED, null);
        }});
        assertTrue(com.fivecord.voice.VoiceNative.load());
        com.fivecord.voice.VoiceConnection.urlOverride = "ws://";
        com.fivecord.voice.AudioIO.testToneHz = 440;
        com.fivecord.voice.VideoSender.testPattern = true;
        com.fivecord.voice.VideoReceiver.testDecodeWithoutSurface = true;
        com.fivecord.net.Gateway.testLog = new java.util.concurrent.CopyOnWriteArrayList<>();
        trackActivities();
    }

    private void voiceTestTeardown(MockVoice... mocks) {
        final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
        if (calls.active()) inst.runOnMainSync(new Runnable() { @Override public void run() { calls.hangUp(); } });
        com.fivecord.voice.VoiceConnection.urlOverride = null;
        com.fivecord.voice.AudioIO.testToneHz = 0;
        com.fivecord.voice.VideoSender.testPattern = false;
        com.fivecord.voice.VideoReceiver.testDecodeWithoutSurface = false;
        com.fivecord.net.Gateway.testLog = null;
        for (MockVoice m : mocks) m.stop();
    }

    /**
     * 3.9: leave the call screen and stay in the call (green banner on every screen, tap to come
     * back); camera on (H.264 out, echoed back as Alice's camera and decoded); watch Alice's screen
     * share on its own stream connection.
     */
    public void testVideoCall() throws Exception {
        voiceTestSetup();
        final MockVoice voice = new MockVoice(), streamSrv = new MockVoice(true);
        voice.start();
        streamSrv.start();
        MockVoice.recorded.clear();
        try {
            final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                    ChatActivity.intent(app, DM, null, "Alice").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(1500);
            Instrumentation.ActivityMonitor callScreen = inst.addMonitor(CallActivity.class.getName(), null, false);
            final com.fivecord.voice.Calls calls = connectCall(DM, voice, ALICE);
            inst.runOnMainSync(new Runnable() { @Override public void run() { CallActivity.open(chat); } });
            final Activity screen = callScreen.waitForActivityWithTimeout(10000);
            assertNotNull(screen);
            inst.removeMonitor(callScreen);

            // Identify offers video; Select Protocol declares H.264; op 12 (no camera) and op 15 went out.
            assertTrue(voice.identify.optBoolean("video"));
            assertEquals("100", voice.identify.optJSONArray("streams").optJSONObject(0).optString("rid"));
            JSONArray codecs = voice.select.optJSONArray("codecs");
            assertNotNull(codecs);
            assertTrue(codecs.toString(), codecs.toString().contains("\"H264\"") && codecs.toString().contains("\"payload_type\":103"));
            waitFor(new Check() { @Override public boolean ok() { return voice.lastVideo != null && voice.sinkWants != null; } }, 10000);
            assertEquals(0, voice.lastVideo.optLong("video_ssrc"));
            assertEquals(100, voice.sinkWants.optInt("any"));
            waitFor(new Check() { @Override public boolean ok() { return calls.hasVideo(ALICE); } }, 10000);

            // Camera on: op 12 announces the stream, the gateway gets self_video, frames flow.
            final View cam = screen.getWindow().getDecorView().findViewWithTag("call_camera");
            assertNotNull(cam);
            inst.runOnMainSync(new Runnable() { @Override public void run() { cam.performClick(); } });
            waitFor(new Check() { @Override public boolean ok() {
                return voice.lastVideo != null && voice.lastVideo.optLong("video_ssrc") == 0x1112; } }, 15000);
            JSONObject st = voice.lastVideo.optJSONArray("streams").optJSONObject(0);
            assertTrue(st.optBoolean("active"));
            assertEquals(0x1113, st.optLong("rtx_ssrc"));
            waitFor(new Check() { @Override public boolean ok() { return voice.videoIn.get() >= 60 && calls.framesSent() >= 10; } }, 30000);
            assertTrue("camera frames encoded and sent: " + calls.framesSent(), calls.framesSent() >= 10);
            assertEquals("the encoder's colour order was checked (emulator: as documented)", "normal",
                    com.fivecord.voice.VideoSender.chromaProbe());
            boolean selfVideo = false;
            for (String g : com.fivecord.net.Gateway.testLog) if (g.startsWith("4 ") && g.contains("\"self_video\":true")) selfVideo = true;
            assertTrue("gateway op 4 says self_video: " + com.fivecord.net.Gateway.testLog, selfVideo);
            // The echo comes back as Alice's camera and decodes.
            waitFor(new Check() { @Override public boolean ok() { return calls.framesDecoded(false) >= 10; } }, 30000);
            assertTrue("Alice's video decoded: " + calls.framesDecoded(false), calls.framesDecoded(false) >= 10);
            assertEquals("no undecryptable packets", 0, voice.badPackets.get());
            settle(800);
            shot(screen, "39_video_call");

            // Minimize: back in the app, call still up, banner on top; tap it to come back.
            final View min = screen.getWindow().getDecorView().findViewWithTag("call_minimize");
            Instrumentation.ActivityMonitor chatMon = inst.addMonitor(ChatActivity.class.getName(), null, false);
            inst.runOnMainSync(new Runnable() { @Override public void run() { min.performClick(); } });
            waitFor(new Check() { @Override public boolean ok() { return screen.isDestroyed(); } }, 10000);
            assertTrue(calls.state() == com.fivecord.voice.Calls.State.CONNECTED);
            settle(1500);
            final Activity back = topActivity();
            assertNotNull(back);
            final View banner = back.getWindow().getDecorView().findViewWithTag("call_banner");
            assertNotNull("call banner on " + back, banner);
            String text = ((TextView) banner).getText().toString();
            assertTrue(text, text.matches("In call with Alice • \\d+:\\d\\d"));
            assertEquals(com.fivecord.util.Palette.get().success, back.getWindow().getStatusBarColor());
            // The camera pauses while the call screen is closed.
            waitFor(new Check() { @Override public boolean ok() { return voice.lastVideo.optLong("video_ssrc") == 0; } }, 10000);
            assertTrue("camera stays wanted", calls.cameraOn());
            shot(back, "39_call_banner");
            Instrumentation.ActivityMonitor again = inst.addMonitor(CallActivity.class.getName(), null, false);
            inst.runOnMainSync(new Runnable() { @Override public void run() { banner.performClick(); } });
            final Activity screen2 = again.waitForActivityWithTimeout(10000);
            assertNotNull("tapping the banner opens the call", screen2);
            inst.removeMonitor(again);
            inst.removeMonitor(chatMon);
            waitFor(new Check() { @Override public boolean ok() { return voice.lastVideo.optLong("video_ssrc") == 0x1112; } }, 15000);
            settle(1000);
            assertNull("no banner on the call screen", screen2.getWindow().getDecorView().findViewWithTag("call_banner"));

            // Alice shares her screen: "Watch" → op 20 → STREAM_CREATE + STREAM_SERVER_UPDATE → stream connection.
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try {
                    calls.onVoiceState(new JSONObject().put("user_id", ALICE).put("channel_id", DM).put("session_id", "a")
                            .put("self_video", true).put("self_stream", true));
                } catch (Exception e) { throw new RuntimeException(e); }
            }});
            waitFor(new Check() { @Override public boolean ok() {
                return screen2.getWindow().getDecorView().findViewWithTag("call_watch_" + ALICE) != null; } }, 10000);
            final View watch = screen2.getWindow().getDecorView().findViewWithTag("call_watch_" + ALICE);
            inst.runOnMainSync(new Runnable() { @Override public void run() { watch.performClick(); } });
            final String key = "call:" + DM + ":" + ALICE;
            waitFor(new Check() { @Override public boolean ok() {
                for (String g : com.fivecord.net.Gateway.testLog) if (g.startsWith("20 ") && g.contains(key)) return true;
                return false; } }, 5000);
            boolean op20 = true;
            assertTrue("op 20 Watch Stream: " + com.fivecord.net.Gateway.testLog, op20);
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try {
                    calls.onStream("STREAM_CREATE", new JSONObject().put("stream_key", key).put("rtc_server_id", "900000000000000999")
                            .put("rtc_channel_id", "900000000000000998").put("region", "us-east").put("paused", false)
                            .put("viewer_ids", new JSONArray().put(ME)));
                    calls.onStream("STREAM_SERVER_UPDATE", new JSONObject().put("stream_key", key).put("token", "stoken")
                            .put("endpoint", "127.0.0.1:" + streamSrv.wsPort));
                } catch (Exception e) { throw new RuntimeException(e); }
            }});
            waitFor(new Check() { @Override public boolean ok() { return streamSrv.select != null; } }, 20000);
            assertEquals("900000000000000999", streamSrv.identify.optString("server_id"));
            assertEquals("stoken", streamSrv.identify.optString("token"));
            assertEquals("a viewer offers no streams", 0, streamSrv.identify.optJSONArray("streams").length());
            assertTrue(streamSrv.select.toString().contains("\"encode\":false"));
            waitFor(new Check() { @Override public boolean ok() { return streamSrv.speakingOps.get() > 0; } }, 10000);
            waitFor(new Check() { @Override public boolean ok() { return calls.framesDecoded(true) >= 10; } }, 30000);
            assertTrue("Alice's screen decoded: " + calls.framesDecoded(true), calls.framesDecoded(true) >= 10);
            waitFor(new Check() { @Override public boolean ok() { return calls.streamShowing(); } }, 10000);
            assertNotNull(screen2.getWindow().getDecorView().findViewWithTag("call_stop_watching"));
            settle(800);
            shot(screen2, "39_watching_screen");

            final View stop = screen2.getWindow().getDecorView().findViewWithTag("call_stop_watching");
            inst.runOnMainSync(new Runnable() { @Override public void run() { stop.performClick(); } });
            assertNull(calls.watching());
            waitFor(new Check() { @Override public boolean ok() {
                for (String g : com.fivecord.net.Gateway.testLog) if (g.startsWith("19 ") && g.contains(key)) return true;
                return false; } }, 5000);
            boolean op19 = true;
            assertTrue("op 19 when you stop watching", op19);
            waitFor(new Check() { @Override public boolean ok() { return streamSrv.closed; } }, 10000);
            assertTrue("the call itself is still up", calls.state() == com.fivecord.voice.Calls.State.CONNECTED);

            final View hang = screen2.getWindow().getDecorView().findViewWithTag("call_hangup");
            inst.runOnMainSync(new Runnable() { @Override public void run() { hang.performClick(); } });
            waitFor(new Check() { @Override public boolean ok() { return voice.closed; } }, 10000);
            settle(1500);
            Activity after = topActivity();
            if (after != null) assertNull("banner gone after hanging up", after.getWindow().getDecorView().findViewWithTag("call_banner"));
        } finally {
            voiceTestTeardown(voice, streamSrv);
        }
    }

    /** 3.9: a group DM call: everyone's tile, the banner names the group. */
    public void testGroupCall() throws Exception {
        voiceTestSetup();
        final String GROUP = "300000000000000011";
        final MockVoice voice = new MockVoice();
        voice.start();
        try {
            final ChatActivity chat = (ChatActivity) inst.startActivitySync(
                    ChatActivity.intent(app, GROUP, null, "Weekend plans").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settle(2000);
            Instrumentation.ActivityMonitor callScreen = inst.addMonitor(CallActivity.class.getName(), null, false);
            assertTrue("call button in a group DM", inst.invokeMenuActionSync(chat, 111, 0));
            final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
            waitFor(new Check() { @Override public boolean ok() { return calls.state() == com.fivecord.voice.Calls.State.CONNECTING; } }, 10000);
            assertTrue(calls.isGroup());
            assertNull("no single peer in a group", calls.peerId());
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try {
                    calls.onVoiceState(new JSONObject().put("user_id", ME).put("channel_id", GROUP).put("session_id", "vsess"));
                    calls.onVoiceServer(new JSONObject().put("channel_id", GROUP).put("guild_id", JSONObject.NULL)
                            .put("token", "vtoken").put("endpoint", "127.0.0.1:" + voice.wsPort));
                } catch (Exception e) { throw new RuntimeException(e); }
            }});
            waitFor(new Check() { @Override public boolean ok() { return calls.state() == com.fivecord.voice.Calls.State.OUTGOING; } }, 30000);
            assertTrue(server.callCalls.toString(), !server.callCalls.isEmpty() && server.callCalls.get(0).startsWith("/call/ring"));
            assertEquals("Waiting for others to join…", calls.statusLine());
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try {
                    calls.onVoiceState(new JSONObject().put("user_id", ALICE).put("channel_id", GROUP).put("session_id", "a"));
                    calls.onVoiceState(new JSONObject().put("user_id", BOB).put("channel_id", GROUP).put("session_id", "b").put("self_mute", true));
                } catch (Exception e) { throw new RuntimeException(e); }
            }});
            assertEquals(com.fivecord.voice.Calls.State.CONNECTED, calls.state());
            assertEquals(2, calls.participants().size());
            assertTrue(calls.bannerText(), calls.bannerText().matches("In call in Weekend plans • \\d+:\\d\\d"));
            final Activity screen = callScreen.waitForActivityWithTimeout(10000);
            assertNotNull(screen);
            inst.removeMonitor(callScreen);
            waitFor(new Check() { @Override public boolean ok() {
                View d = screen.getWindow().getDecorView();
                return d.findViewWithTag("tile_" + ALICE) != null && d.findViewWithTag("tile_" + BOB) != null
                        && d.findViewWithTag("tile_" + ME) != null; } }, 10000);
            settle(1000);
            shot(screen, "39_group_call");
            // Bob leaves: still connected with Alice. Alice leaves: back to waiting, still in the call.
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try { calls.onVoiceState(new JSONObject().put("user_id", BOB).put("channel_id", JSONObject.NULL).put("session_id", "b")); }
                catch (Exception e) { throw new RuntimeException(e); }
            }});
            assertEquals(com.fivecord.voice.Calls.State.CONNECTED, calls.state());
            assertTrue(calls.bannerText().startsWith("In call in Weekend plans"));
            inst.runOnMainSync(new Runnable() { @Override public void run() {
                try { calls.onVoiceState(new JSONObject().put("user_id", ALICE).put("channel_id", JSONObject.NULL).put("session_id", "a")); }
                catch (Exception e) { throw new RuntimeException(e); }
            }});
            assertEquals(com.fivecord.voice.Calls.State.OUTGOING, calls.state());
        } finally {
            voiceTestTeardown(voice);
        }
    }

    private static volatile Activity resumed;
    private static boolean tracking;

    /** The activity in front, as the lifecycle callbacks saw it (registered by voiceTestSetup). */
    private Activity topActivity() {
        inst.waitForIdleSync();
        return resumed;
    }

    private void trackActivities() {
        if (tracking) return;
        tracking = true;
        app.registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, android.os.Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityResumed(Activity a) { resumed = a; }
            @Override public void onActivityPaused(Activity a) { if (resumed == a) resumed = null; }
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, android.os.Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        });
    }

    /** Discord's remote auth gateway (QR login) in miniature: hello, init, nonce proof, fingerprint, ticket. */
    static final class MockRemoteAuth {
        final java.net.ServerSocket ss;
        final int port;
        static volatile java.security.PublicKey lastKey;
        volatile boolean proofOk;
        volatile String origin;
        private final byte[] nonce = new byte[32];
        private OutputStream out;
        private volatile boolean stopped;

        MockRemoteAuth() throws Exception {
            ss = new java.net.ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
            port = ss.getLocalPort();
            new java.security.SecureRandom().nextBytes(nonce);
        }

        void start() { new Thread(new Runnable() { @Override public void run() { serve(); } }, "mock-remote-auth").start(); }
        void stop() { stopped = true; try { ss.close(); } catch (Exception ignored) {} }

        static String enc(java.security.PublicKey k, byte[] data) throws Exception {
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("RSA/ECB/OAEPPadding");
            c.init(javax.crypto.Cipher.ENCRYPT_MODE, k, new javax.crypto.spec.OAEPParameterSpec("SHA-256", "MGF1",
                    java.security.spec.MGF1ParameterSpec.SHA256, javax.crypto.spec.PSource.PSpecified.DEFAULT));
            return android.util.Base64.encodeToString(c.doFinal(data), android.util.Base64.NO_WRAP);
        }

        private void serve() {
            while (!stopped) {
                java.net.Socket s;
                try { s = ss.accept(); } catch (Exception e) { return; }
                try {
                    InputStream in = s.getInputStream();
                    out = s.getOutputStream();
                    String keyHdr = null;
                    StringBuilder line = new StringBuilder();
                    int c;
                    while ((c = in.read()) >= 0) {
                        if (c == '\n') {
                            String l = line.toString().trim();
                            if (l.isEmpty()) break;
                            if (l.toLowerCase().startsWith("sec-websocket-key:")) keyHdr = l.substring(18).trim();
                            if (l.toLowerCase().startsWith("origin:")) origin = l.substring(7).trim();
                            line.setLength(0);
                        } else line.append((char) c);
                    }
                    java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-1");
                    String accept = android.util.Base64.encodeToString(
                            sha.digest((keyHdr + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes("US-ASCII")), android.util.Base64.NO_WRAP);
                    out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                            + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes("US-ASCII"));
                    send(new JSONObject().put("op", "hello").put("heartbeat_interval", 41250).put("timeout_ms", 120000));
                    while (true) {
                        int b0 = in.read(), b1 = in.read();
                        if (b0 < 0 || b1 < 0) break;
                        int op = b0 & 0x0F;
                        long len = b1 & 0x7F;
                        if (len == 126) len = (in.read() << 8) | in.read();
                        else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
                        byte[] mask = new byte[4];
                        if ((b1 & 0x80) != 0) for (int i = 0; i < 4; i++) mask[i] = (byte) in.read();
                        byte[] data = new byte[(int) len];
                        for (int i = 0; i < len; i++) data[i] = (byte) (in.read() ^ mask[i & 3]);
                        android.util.Log.i("5Cord/MockRA", "frame op " + op + " " + (op == 1 ? new String(data, "UTF-8") : ""));
                        if (op == 8) break;
                        if (op == 9) frame(0x8A, data);
                        if (op == 1) onJson(new JSONObject(new String(data, "UTF-8")));
                    }
                } catch (Exception e) {
                    android.util.Log.w("5Cord/MockRA", "ws", e);
                } finally {
                    android.util.Log.i("5Cord/MockRA", "connection ended");
                    try { s.close(); } catch (Exception ignored) {}
                }
            }
        }

        private synchronized void frame(int b0, byte[] p) throws Exception {
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            f.write(b0);
            if (p.length < 126) f.write(p.length);
            else { f.write(126); f.write(p.length >> 8); f.write(p.length & 0xFF); }
            f.write(p);
            out.write(f.toByteArray());
            out.flush();
        }

        private void send(JSONObject o) throws Exception { frame(0x81, o.toString().getBytes("UTF-8")); }

        private void onJson(JSONObject o) throws Exception {
            switch (o.optString("op")) {
                case "init":
                    lastKey = java.security.KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.X509EncodedKeySpec(
                            android.util.Base64.decode(o.getString("encoded_public_key"), android.util.Base64.DEFAULT)));
                    send(new JSONObject().put("op", "nonce_proof").put("encrypted_nonce", enc(lastKey, nonce)));
                    break;
                case "nonce_proof": {
                    byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(nonce);
                    String want = android.util.Base64.encodeToString(h, android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
                    proofOk = want.equals(o.optString("proof"));
                    if (proofOk) send(new JSONObject().put("op", "pending_remote_init").put("fingerprint", "fp-test-123"));
                    break;
                }
                case "heartbeat": send(new JSONObject().put("op", "heartbeat_ack")); break;
                default:
            }
        }

        /** The other phone scanned the code and approved. */
        void approve() throws Exception {
            send(new JSONObject().put("op", "pending_ticket").put("encrypted_user_payload", enc(lastKey, (ME + ":0:a1b2c3:me").getBytes("UTF-8"))));
            Thread.sleep(500);
            send(new JSONObject().put("op", "pending_login").put("ticket", "qr-ticket-1"));
        }
    }

    /** Discord's voice gateway (just enough of RFC 6455) + media server (UDP) in miniature. */
    static final class MockVoice {
        final java.net.ServerSocket ws;
        final java.net.DatagramSocket udp;
        final int wsPort;
        final byte[] key = new byte[32];
        volatile JSONObject identify, select;
        volatile int discoveredPort;
        volatile boolean closed, speakingOn, speakingOff, speakingBeforeAudio;
        final AtomicInteger opusIn = new AtomicInteger(), silenceIn = new AtomicInteger(), badPackets = new AtomicInteger();
        /** 3.9 video: packets in, RTCP keyframe requests in, op 12 / op 15 as sent by the client. */
        final AtomicInteger speakingOps = new AtomicInteger();
        final AtomicInteger videoIn = new AtomicInteger(), pliIn = new AtomicInteger(), rtcpIn = new AtomicInteger();
        volatile JSONObject lastVideo, sinkWants;
        /** A screen-share server: no send streams; replays {@link #recorded} video as Alice's screen. */
        final boolean streamServer;
        /** The client's camera packets as the call server saw them: [header(16), plaintext]. */
        static final List<byte[][]> recorded = new java.util.concurrent.CopyOnWriteArrayList<>();
        private volatile java.net.SocketAddress client;
        private int nonceOut = 1, seqOut, videoSeqOut;
        private OutputStream wsOut;
        private volatile boolean stopped;

        MockVoice() throws Exception { this(false); }

        MockVoice(boolean streamServer) throws Exception {
            this.streamServer = streamServer;
            ws = new java.net.ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
            udp = new java.net.DatagramSocket(0, InetAddress.getByName("127.0.0.1"));
            wsPort = ws.getLocalPort();
            new java.util.Random(7).nextBytes(key);
        }

        void start() {
            new Thread(new Runnable() { @Override public void run() { serveWs(); } }, "mock-voice-ws").start();
            new Thread(new Runnable() { @Override public void run() { serveUdp(); } }, "mock-voice-udp").start();
        }

        void stop() {
            stopped = true;
            try { ws.close(); } catch (Exception ignored) {}
            udp.close();
        }

        private void serveWs() {
            while (!stopped) {
                java.net.Socket s;
                try { s = ws.accept(); } catch (Exception e) { return; }
                try {
                    InputStream in = s.getInputStream();
                    wsOut = s.getOutputStream();
                    String keyHdr = null;
                    StringBuilder line = new StringBuilder();
                    int c, prev = 0;
                    while ((c = in.read()) >= 0) {           // headers
                        if (c == '\n') {
                            String l = line.toString().trim();
                            if (l.isEmpty()) break;
                            if (l.toLowerCase().startsWith("sec-websocket-key:")) keyHdr = l.substring(18).trim();
                            line.setLength(0);
                        } else line.append((char) c);
                        prev = c;
                    }
                    java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-1");
                    String accept = android.util.Base64.encodeToString(
                            sha.digest((keyHdr + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes("US-ASCII")), android.util.Base64.NO_WRAP);
                    wsOut.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                            + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes("US-ASCII"));
                    sendJson(8, new JSONObject().put("heartbeat_interval", 1000));
                    while (true) {
                        int b0 = in.read(), b1 = in.read();
                        if (b0 < 0 || b1 < 0) break;
                        int op = b0 & 0x0F;
                        long len = b1 & 0x7F;
                        if (len == 126) len = (in.read() << 8) | in.read();
                        else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
                        byte[] mask = new byte[4];
                        if ((b1 & 0x80) != 0) for (int i = 0; i < 4; i++) mask[i] = (byte) in.read();
                        byte[] data = new byte[(int) len];
                        for (int i = 0; i < len; i++) data[i] = (byte) (in.read() ^ mask[i & 3]);
                        if (op == 8) break;
                        if (op == 1) onJson(new JSONObject(new String(data, "UTF-8")));
                    }
                } catch (Exception e) {
                    android.util.Log.w("5Cord/MockVoice", "ws", e);
                } finally {
                    closed = true;
                    try { s.close(); } catch (Exception ignored) {}
                }
            }
        }

        private synchronized void sendJson(int op, Object d) throws Exception {
            byte[] p = new JSONObject().put("op", op).put("d", d).toString().getBytes("UTF-8");
            ByteArrayOutputStream f = new ByteArrayOutputStream();
            f.write(0x81);
            if (p.length < 126) f.write(p.length);
            else { f.write(126); f.write(p.length >> 8); f.write(p.length & 0xFF); }
            f.write(p);
            wsOut.write(f.toByteArray());
            wsOut.flush();
        }

        private void onJson(JSONObject o) throws Exception {
            JSONObject d = o.optJSONObject("d");
            switch (o.optInt("op")) {
                case 0: {
                    identify = d;
                    JSONArray streams = new JSONArray();
                    if (d.optJSONArray("streams") != null && d.optJSONArray("streams").length() > 0) {
                        streams.put(new JSONObject().put("type", "video").put("rid", "100").put("quality", 100)
                                .put("ssrc", 0x1112).put("rtx_ssrc", 0x1113).put("active", false));
                    }
                    sendJson(2, new JSONObject().put("ssrc", streamServer ? 0x7777 : 0x1111).put("ip", "127.0.0.1")
                            .put("port", udp.getLocalPort()).put("streams", streams)
                            .put("modes", new JSONArray().put("aead_xchacha20_poly1305_rtpsize").put("aead_aes256_gcm_rtpsize")));
                    break;
                }
                case 12: lastVideo = d; break;
                case 15: sinkWants = d; break;
                case 1: {
                    select = d;
                    JSONArray k = new JSONArray();
                    for (byte b : key) k.put(b & 0xFF);
                    if (streamServer) {
                        // The streamer's video state can come before the session description.
                        sendJson(12, new JSONObject().put("user_id", ALICE).put("audio_ssrc", 0x5554).put("video_ssrc", 0x5555)
                                .put("streams", new JSONArray().put(new JSONObject().put("type", "video").put("rid", "100")
                                        .put("ssrc", 0x5555).put("rtx_ssrc", 0x5556).put("active", true).put("quality", 100))));
                    }
                    sendJson(4, new JSONObject().put("mode", "aead_aes256_gcm_rtpsize").put("secret_key", k)
                            .put("dave_protocol_version", 0).put("audio_codec", "opus").put("video_codec", "H264"));
                    sendJson(11, new JSONObject().put("user_ids", new JSONArray().put(ALICE)));
                    if (streamServer) {
                        new Thread(new Runnable() { @Override public void run() { replay(); } }, "mock-stream-replay").start();
                    } else {
                        sendJson(5, new JSONObject().put("user_id", ALICE).put("ssrc", 0x2222).put("speaking", 1));
                        // Alice's camera is on: we echo the client's own video back as hers (ssrc 0x2223).
                        sendJson(12, new JSONObject().put("user_id", ALICE).put("audio_ssrc", 0x2222).put("video_ssrc", 0x2223)
                                .put("streams", new JSONArray().put(new JSONObject().put("type", "video").put("rid", "100")
                                        .put("ssrc", 0x2223).put("rtx_ssrc", 0x2224).put("active", true).put("quality", 100))));
                    }
                    break;
                }
                case 3: sendJson(6, new JSONObject().put("t", d.optLong("t"))); break;
                case 5:
                    speakingOps.incrementAndGet();
                    if (d.optInt("speaking") == 1) { speakingOn = true; if (opusIn.get() == 0) speakingBeforeAudio = true; }
                    else speakingOff = true;
                    break;
                default: break;
            }
        }

        private void serveUdp() {
            byte[] buf = new byte[2048];
            while (!stopped) {
                try {
                    java.net.DatagramPacket p = new java.net.DatagramPacket(buf, buf.length);
                    udp.receive(p);
                    int n = p.getLength();
                    if (n == 74 && buf[1] == 1) {
                        client = p.getSocketAddress();
                        discoveredPort = p.getPort();
                        byte[] r = new byte[74];
                        r[1] = 2; r[3] = 70;
                        System.arraycopy(buf, 4, r, 4, 4);
                        byte[] ip = "127.0.0.1".getBytes("US-ASCII");
                        System.arraycopy(ip, 0, r, 8, ip.length);
                        r[72] = (byte) (p.getPort() >> 8); r[73] = (byte) p.getPort();
                        udp.send(new java.net.DatagramPacket(r, 74, p.getSocketAddress()));
                        continue;
                    }
                    int b1 = buf[1] & 0xFF;
                    if (b1 >= 200 && b1 <= 206) {                 // RTCP: 8-byte clear header
                        try {
                            crypt(javax.crypto.Cipher.DECRYPT_MODE, buf, 0, 8, buf, 8, n - 12, buf, n - 4);
                            rtcpIn.incrementAndGet();
                            if (b1 == 206 && (buf[0] & 0x1F) == 1) pliIn.incrementAndGet();
                        } catch (Exception e) { badPackets.incrementAndGet(); }
                        continue;
                    }
                    int aad = 12 + ((buf[0] & 0x10) != 0 ? 4 : 0);
                    byte[] plain;
                    try { plain = crypt(javax.crypto.Cipher.DECRYPT_MODE, buf, 0, aad, buf, aad, n - aad - 4, buf, n - 4); }
                    catch (Exception e) { badPackets.incrementAndGet(); continue; }
                    if ((buf[1] & 0x7F) == 103) {
                        videoIn.incrementAndGet();
                        byte[] hdr = java.util.Arrays.copyOf(buf, aad);
                        if (recorded.size() < 400) recorded.add(new byte[][]{hdr.clone(), plain});
                        sendVideo(hdr, plain, 0x2223);
                        continue;
                    }
                    if (plain.length == 3 && (plain[0] & 0xFF) == 0xF8 && (plain[1] & 0xFF) == 0xFF && (plain[2] & 0xFF) == 0xFE) {
                        silenceIn.incrementAndGet();
                        continue;
                    }
                    if (!speakingOn) speakingBeforeAudio = false;
                    opusIn.incrementAndGet();
                    // Echo it back as Alice (ssrc 0x2222), re-sealed like the SFU would.
                    byte[] hdr = new byte[12];
                    System.arraycopy(buf, 0, hdr, 0, 12);
                    hdr[2] = (byte) (seqOut >> 8); hdr[3] = (byte) seqOut; seqOut++;
                    hdr[8] = 0; hdr[9] = 0; hdr[10] = 0x22; hdr[11] = 0x22;
                    byte[] nonce = {(byte) (nonceOut >> 24), (byte) (nonceOut >> 16), (byte) (nonceOut >> 8), (byte) nonceOut};
                    nonceOut++;
                    byte[] sealed = crypt(javax.crypto.Cipher.ENCRYPT_MODE, hdr, 0, 12, plain, 0, plain.length, nonce, 0);
                    byte[] out = new byte[12 + sealed.length + 4];
                    System.arraycopy(hdr, 0, out, 0, 12);
                    System.arraycopy(sealed, 0, out, 12, sealed.length);
                    System.arraycopy(nonce, 0, out, 12 + sealed.length, 4);
                    if (client != null) udp.send(new java.net.DatagramPacket(out, out.length, client));
                } catch (Exception e) {
                    if (!stopped) android.util.Log.w("5Cord/MockVoice", "udp", e);
                }
            }
        }

        /** Re-seal a video packet as someone else's (ssrc), like the SFU forwarding it. */
        private synchronized void sendVideo(byte[] hdr, byte[] plain, int ssrc) throws Exception {
            hdr = hdr.clone();
            hdr[2] = (byte) (videoSeqOut >> 8); hdr[3] = (byte) videoSeqOut; videoSeqOut++;
            hdr[8] = (byte) (ssrc >> 24); hdr[9] = (byte) (ssrc >> 16); hdr[10] = (byte) (ssrc >> 8); hdr[11] = (byte) ssrc;
            byte[] nonce = {(byte) (nonceOut >> 24), (byte) (nonceOut >> 16), (byte) (nonceOut >> 8), (byte) nonceOut};
            nonceOut++;
            byte[] sealed = crypt(javax.crypto.Cipher.ENCRYPT_MODE, hdr, 0, hdr.length, plain, 0, plain.length, nonce, 0);
            byte[] out = new byte[hdr.length + sealed.length + 4];
            System.arraycopy(hdr, 0, out, 0, hdr.length);
            System.arraycopy(sealed, 0, out, hdr.length, sealed.length);
            System.arraycopy(nonce, 0, out, hdr.length + sealed.length, 4);
            if (client != null) udp.send(new java.net.DatagramPacket(out, out.length, client));
        }

        /** Screen share: play the recorded camera packets to the viewer as Alice's screen. */
        private void replay() {
            try {
                for (int round = 0; round < 3 && !stopped; round++) {
                    while (client == null && !stopped) Thread.sleep(50);
                    for (byte[][] pk : recorded) {
                        if (stopped) return;
                        sendVideo(pk[0], pk[1], 0x5555);
                        if ((pk[0][1] & 0x80) != 0) Thread.sleep(40);       // frame done: pace like 25 fps
                    }
                }
            } catch (Exception e) {
                if (!stopped) android.util.Log.w("5Cord/MockVoice", "replay", e);
            }
        }

        private byte[] crypt(int mode, byte[] aad, int aadOff, int aadLen, byte[] data, int off, int len,
                             byte[] nonceSrc, int nonceOff) throws Exception {
            byte[] nonce = new byte[12];
            System.arraycopy(nonceSrc, nonceOff, nonce, 0, 4);
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, new javax.crypto.spec.SecretKeySpec(key, "AES"), new javax.crypto.spec.GCMParameterSpec(128, nonce));
            c.updateAAD(aad, aadOff, aadLen);
            return c.doFinal(data, off, len);
        }
    }

    static final class Mock implements Runnable {
        final ServerSocket ss;
        final int port;
        final AtomicInteger hits = new AtomicInteger();
        volatile boolean olderRequested, acked;
        volatile String posted, uploadPayload, uploadName, uploadType, upload2Name, upload2Type;
        volatile byte[] uploadedFile, upload2;
        final java.util.concurrent.atomic.AtomicInteger typingHits = new java.util.concurrent.atomic.AtomicInteger(),
                searchHits = new java.util.concurrent.atomic.AtomicInteger();
        volatile String lastSearch;
        volatile boolean aroundRequested;
        volatile String createdThread;
        final List<String> settingsPatches = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<String> relCalls = new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<String> threadMembership = java.util.Collections.synchronizedList(new ArrayList<String>());
        final AtomicInteger avatarHits = new AtomicInteger(), emojiHits = new AtomicInteger(), profileHits = new AtomicInteger();
        final List<String> reactionCalls = new java.util.concurrent.CopyOnWriteArrayList<>();
        /** 3.6: saved messages (reminders) and message request previews. */
        final List<String> savedCalls = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile String savedId;
        final AtomicInteger previewHits = new AtomicInteger();
        volatile boolean customAvatar;
        /** v3: the channel page ends with a poll, an invite link and a spoiler picture. */
        volatile boolean v3Page;
        /** 3.3: bot components, V2 layout, ephemeral, blocked, voice message. */
        volatile boolean parityPage;
        final List<String> interactions = new java.util.concurrent.CopyOnWriteArrayList<>();
        /** 3.8: DM call ring / stop-ringing requests. */
        final List<String> callCalls = new java.util.concurrent.CopyOnWriteArrayList<>();
        String interaction(String needle) { for (String x : interactions) if (x.contains(needle)) return x; return null; }
        byte[] ogg, mp4, extra;
        /** 3.7: the codec pack (read from /data/local/tmp), served damaged when asked. */
        volatile boolean codecDamaged;
        final java.util.concurrent.atomic.AtomicInteger codecHits = new java.util.concurrent.atomic.AtomicInteger();
        /** 3.4: a video and a picture at the end of the page; voice message upload steps. */
        volatile boolean page34, profileTheme;
        /** 3.7: alt text picture, spoiler video and file, a clip. */
        volatile boolean page37;
        /** 3.10: DM page ends with three call messages (ended, missed, ongoing). */
        volatile boolean callPage;
        /** 3.11: server pages (settings, events, onboarding, Discover, admin, moderation, audit log, AutoMod). */
        final List<String> srvCalls = new java.util.concurrent.CopyOnWriteArrayList<>();
        final java.util.Map<String, JSONObject> guildSettings = new java.util.concurrent.ConcurrentHashMap<>();
        final ThreadLocal<String> auditReason = new ThreadLocal<>();
        final ThreadLocal<Integer> srvCode = new ThreadLocal<>();
        volatile boolean adminMode, autoModPage;
        String srvCall(String needle) { for (String x : srvCalls) if (x.contains(needle)) return x; return null; }
        volatile String voiceSlot, voicePost;
        volatile byte[] voiceFile;
        final List<String> v3Calls = new java.util.concurrent.CopyOnWriteArrayList<>();
        final ThreadLocal<String> curAuth = new ThreadLocal<>();
        final ThreadLocal<byte[]> rawBody = new ThreadLocal<>();
        final ThreadLocal<Socket> curSock = new ThreadLocal<>();
        /** Simulate no connection for message history (socket closed without an answer). */
        volatile boolean dropMessages;
        final List<String> authCalls = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile boolean stopped;
        byte[] png;

        Mock() throws Exception {
            ss = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
            port = ss.getLocalPort();
            Bitmap b = Bitmap.createBitmap(600, 400, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(b);
            c.drawColor(Color.rgb(88, 101, 242));
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setTextSize(90);
            c.drawText("5Cord", 170, 230, p);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, bo);
            png = bo.toByteArray();
        }

        void start() { Thread t = new Thread(this, "mock"); t.setDaemon(true); t.start(); }
        void stop() throws Exception { stopped = true; ss.close(); }

        @Override public void run() {
            while (!stopped) {
                try {
                    final Socket s = ss.accept();
                    android.util.Log.i("5Cord/Mock", "accepted");
                    new Thread(new Runnable() { @Override public void run() { handle(s); } }).start();
                } catch (Exception e) { return; }
            }
        }

        private void handle(Socket s) {
            try {
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                while (true) {
                    String line = readLine(in);
                    if (line == null || line.length() == 0) break;
                    String[] req = line.split(" ");
                    int len = 0;
                    String h, ctype = "";
                    curSock.set(s);
                    curAuth.set(null);
                    auditReason.set(null);
                    mfaAuth.set(null);
                    while ((h = readLine(in)) != null && h.length() > 0) {
                        if (h.toLowerCase().startsWith("authorization:")) curAuth.set(h.substring(14).trim());
                        if (h.toLowerCase().startsWith("content-length:")) len = Integer.parseInt(h.substring(15).trim());
                        if (h.toLowerCase().startsWith("content-type:")) ctype = h.substring(13).trim();
                        if (h.toLowerCase().startsWith("x-discord-mfa-authorization:")) mfaAuth.set(h.substring(28).trim());
                        if (h.toLowerCase().startsWith("x-audit-log-reason:")) auditReason.set(java.net.URLDecoder.decode(h.substring(19).trim(), "UTF-8"));
                    }
                    byte[] body = new byte[len];
                    int got = 0;
                    while (got < len) { int n = in.read(body, got, len - got); if (n < 0) break; got += n; }
                    if (ctype.startsWith("multipart/form-data")) multipart(ctype, body);
                    rawBody.set(body);
                    respond(out, req[0], req[1], new String(body, "UTF-8"));
                }
                s.close();
            } catch (Exception e) { android.util.Log.e("5Cord/Mock", "handler failed", e); }
        }

        /** Pull payload_json and files[0] out of a multipart body (ISO-8859-1 keeps byte offsets). */
        private void multipart(String ctype, byte[] body) throws Exception {
            String boundary = "--" + ctype.substring(ctype.indexOf("boundary=") + 9).replace("\"", "");
            String s = new String(body, "ISO-8859-1");
            String payload = null, name = null, type = null;
            byte[] file = null;
            for (String part : s.split(java.util.regex.Pattern.quote(boundary))) {
                int sep = part.indexOf("\r\n\r\n");
                if (sep < 0) continue;
                String head = part.substring(0, sep);
                String data = part.substring(sep + 4, part.endsWith("\r\n") ? part.length() - 2 : part.length());
                if (head.contains("name=\"payload_json\"")) payload = new String(data.getBytes("ISO-8859-1"), "UTF-8");
                else if (head.contains("name=\"files[0]\"")) {
                    int f = head.indexOf("filename=\"") + 10;
                    name = head.substring(f, head.indexOf('"', f));
                    int t = head.toLowerCase().indexOf("content-type:");
                    type = head.substring(t + 13).trim();
                    int nl = type.indexOf('\r');
                    if (nl >= 0) type = type.substring(0, nl);
                    file = data.getBytes("ISO-8859-1");
                } else if (head.contains("name=\"files[1]\"")) {
                    int f = head.indexOf("filename=\"") + 10;
                    upload2Name = head.substring(f, head.indexOf('"', f));
                    int t = head.toLowerCase().indexOf("content-type:");
                    String ty = head.substring(t + 13).trim();
                    int nl = ty.indexOf('\r');
                    upload2Type = nl >= 0 ? ty.substring(0, nl) : ty;
                    upload2 = data.getBytes("ISO-8859-1");
                }
            }
            uploadPayload = payload;
            uploadName = name;
            uploadType = type;
            uploadedFile = file;
        }

        private static String readLine(InputStream in) throws Exception {
            StringBuilder sb = new StringBuilder();
            int c;
            while ((c = in.read()) >= 0) {
                if (c == '\n') return sb.toString().replace("\r", "");
                sb.append((char) c);
            }
            return sb.length() == 0 ? null : sb.toString();
        }

        /** 3.11 server endpoints; null when the path isn't one of them. */
        private byte[] servers(String method, String path, String body) throws Exception {
            srvCode.set(200);
            String p = path.startsWith("/api/v9") ? path.substring(7) : path;
            String q = p.contains("?") ? p.substring(p.indexOf('?')) : "";
            p = p.contains("?") ? p.substring(0, p.indexOf('?')) : p;
            String rec = method + " " + p + q + " " + body + (auditReason.get() != null ? " reason=" + auditReason.get() : "");
            String[] seg = p.split("/");   // "", "guilds", id, ...
            if (p.matches("/users/@me/guilds/\\d+/settings")) {
                srvCalls.add(rec);
                v3Calls.add(method + " " + path + " " + body);
                String gid = seg[4];
                JSONObject st = guildSettings.get(gid);
                if (st == null) {
                    st = new JSONObject().put("guild_id", gid).put("message_notifications", 3).put("suppress_everyone", false)
                            .put("suppress_roles", false).put("mobile_push", true).put("hide_muted_channels", false).put("muted", false)
                            .put("flags", 0).put("channel_overrides", new JSONObject());
                    guildSettings.put(gid, st);
                }
                JSONObject b = new JSONObject(body.isEmpty() ? "{}" : body);
                java.util.Iterator<String> it = b.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (!k.equals("channel_overrides")) { st.put(k, b.get(k)); continue; }
                    JSONObject ov = b.getJSONObject(k), mine = st.getJSONObject("channel_overrides");
                    java.util.Iterator<String> ci = ov.keys();
                    while (ci.hasNext()) {
                        String cid = ci.next();
                        JSONObject cur = mine.optJSONObject(cid);
                        if (cur == null) { cur = new JSONObject().put("channel_id", cid).put("message_notifications", 3).put("muted", false).put("flags", 0); mine.put(cid, cur); }
                        JSONObject ch = ov.getJSONObject(cid);
                        java.util.Iterator<String> fi = ch.keys();
                        while (fi.hasNext()) { String f = fi.next(); cur.put(f, ch.get(f)); }
                    }
                }
                JSONObject outj = new JSONObject(st.toString());
                JSONArray arr = new JSONArray();
                JSONObject mine = st.getJSONObject("channel_overrides");
                java.util.Iterator<String> ci = mine.keys();
                while (ci.hasNext()) arr.put(mine.get(ci.next()));
                outj.put("channel_overrides", arr);
                return outj.toString().getBytes("UTF-8");
            }
            if (p.equals("/users/@me/scheduled-events")) {
                srvCalls.add(rec);
                return new JSONArray().put(new JSONObject().put("guild_scheduled_event_id", "900000000000000002").put("user_id", ME).put("response", 1))
                        .toString().getBytes("UTF-8");
            }
            if (p.matches("/guilds/\\d+/scheduled-events/\\d+/users/@me")) { srvCalls.add(rec); srvCode.set(204); return new byte[0]; }
            if (p.matches("/guilds/\\d+/scheduled-events")) {
                srvCalls.add(rec);
                java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'+00:00'", java.util.Locale.US);
                iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                long now = System.currentTimeMillis();
                return new JSONArray()
                        .put(new JSONObject().put("id", "900000000000000001").put("guild_id", GUILD).put("name", "S4 repair meetup")
                                .put("description", "Bring your phone, we bring the spudgers.").put("status", 1).put("entity_type", 3)
                                .put("entity_metadata", new JSONObject().put("location", "Main Street Library"))
                                .put("scheduled_start_time", iso.format(new java.util.Date(now + 26 * 3600000L)))
                                .put("scheduled_end_time", iso.format(new java.util.Date(now + 29 * 3600000L)))
                                .put("creator_id", ALICE).put("user_count", 12))
                        .put(new JSONObject().put("id", "900000000000000002").put("guild_id", GUILD).put("name", "Ask a modder")
                                .put("status", 2).put("entity_type", 2).put("channel_id", "300000000000000090")
                                .put("scheduled_start_time", iso.format(new java.util.Date(now - 600000L)))
                                .put("creator_id", BOB).put("user_count", 5))
                        .toString().getBytes("UTF-8");
            }
            if (p.matches("/guilds/\\d+/onboarding")) {
                srvCalls.add(rec);
                JSONObject emoji = new JSONObject().put("id", JSONObject.NULL).put("name", "\uD83D\uDCF1");
                return new JSONObject().put("guild_id", GUILD).put("enabled", true).put("mode", 0).put("responses", new JSONArray())
                        .put("default_channel_ids", new JSONArray().put(GENERAL))
                        .put("prompts", new JSONArray()
                                .put(new JSONObject().put("id", "910000000000000001").put("title", "Which phone do you use?").put("single_select", true)
                                        .put("required", true).put("in_onboarding", true).put("options", new JSONArray()
                                                .put(new JSONObject().put("id", "920000000000000001").put("title", "Galaxy S4").put("emoji", emoji)
                                                        .put("description", "The best one").put("channel_ids", new JSONArray().put(RANDOM)).put("role_ids", new JSONArray()))
                                                .put(new JSONObject().put("id", "920000000000000002").put("title", "Something newer")
                                                        .put("channel_ids", new JSONArray()).put("role_ids", new JSONArray()))))
                                .put(new JSONObject().put("id", "910000000000000002").put("title", "Interests").put("single_select", false)
                                        .put("required", false).put("in_onboarding", true).put("options", new JSONArray()
                                                .put(new JSONObject().put("id", "920000000000000003").put("title", "Custom ROMs"))
                                                .put(new JSONObject().put("id", "920000000000000004").put("title", "Repairs")))))
                        .toString().getBytes("UTF-8");
            }
            if (p.matches("/guilds/\\d+/onboarding-responses")) { srvCalls.add(rec); return "{}".getBytes("UTF-8"); }
            if (p.startsWith("/discoverable-guilds")) {
                srvCalls.add(rec);
                int off = q.contains("offset=") ? Integer.parseInt(q.substring(q.indexOf("offset=") + 7).split("&")[0]) : 0;
                JSONArray gs = new JSONArray();
                if (p.endsWith("/search")) {
                    gs.put(new JSONObject().put("id", "200000000000000005").put("name", "Retro Phones Hub").put("description", "Old phones, new tricks")
                            .put("approximate_member_count", 1234).put("approximate_presence_count", 321).put("features", new JSONArray().put("COMMUNITY")));
                    return new JSONObject().put("guilds", gs).put("total", 1).put("offset", off).put("limit", 24).toString().getBytes("UTF-8");
                }
                String[] names = { "Android Classics", "Pixel Art", "Retro Gaming", "Linux Phones", "Photography" };
                for (int i = off; i < Math.min(names.length, off + 3); i++)
                    gs.put(new JSONObject().put("id", "20000000000000006" + i).put("name", names[i]).put("description", "A community about " + names[i].toLowerCase())
                            .put("approximate_member_count", 50000 + i * 1000).put("approximate_presence_count", 9000 + i * 100)
                            .put("features", new JSONArray().put("COMMUNITY").put(i == 0 ? "VERIFIED" : "DISCOVERABLE")));
                return new JSONObject().put("guilds", gs).put("total", names.length).put("offset", off).put("limit", 24).toString().getBytes("UTF-8");
            }
            if (p.matches("/guilds/\\d+/members/@me") && method.equals("PUT")) {
                srvCalls.add(rec);
                return new JSONObject().put("id", seg[2]).put("name", "Retro Phones Hub").toString().getBytes("UTF-8");
            }
            if (p.matches("/guilds/\\d+/bans")) {
                srvCalls.add(rec);
                return new JSONArray().put(new JSONObject().put("reason", "spam links").put("user", user(DAVE, "dave", null)))
                        .toString().getBytes("UTF-8");
            }
            if (p.matches("/guilds/\\d+/(bans|members)/\\d+")) { srvCalls.add(rec); srvCode.set(204); return new byte[0]; }
            if (p.matches("/guilds/\\d+/audit-logs")) {
                srvCalls.add(rec);
                JSONArray es = new JSONArray()
                        .put(new JSONObject().put("id", "930000000000000005").put("action_type", 22).put("user_id", ALICE).put("target_id", DAVE).put("reason", "spam links"))
                        .put(new JSONObject().put("id", "930000000000000004").put("action_type", 24).put("user_id", ALICE).put("target_id", BOB)
                                .put("changes", new JSONArray().put(new JSONObject().put("key", "communication_disabled_until").put("new_value", "2030-01-01T00:00:00+00:00"))))
                        .put(new JSONObject().put("id", "930000000000000003").put("action_type", 31).put("user_id", ALICE).put("target_id", ROLE_MOD)
                                .put("changes", new JSONArray().put(new JSONObject().put("key", "color").put("old_value", 0).put("new_value", 0x2ECC71))))
                        .put(new JSONObject().put("id", "930000000000000002").put("action_type", 10).put("user_id", ALICE).put("target_id", RANDOM)
                                .put("changes", new JSONArray().put(new JSONObject().put("key", "name").put("new_value", "random"))))
                        .put(new JSONObject().put("id", "930000000000000001").put("action_type", 72).put("user_id", ALICE).put("target_id", BOB)
                                .put("options", new JSONObject().put("channel_id", GENERAL).put("count", "3")));
                if (q.contains("action_type=22")) { JSONArray f = new JSONArray(); f.put(es.get(0)); es = f; }
                return new JSONObject().put("audit_log_entries", es)
                        .put("users", new JSONArray().put(user(ALICE, "alice", "Alice")).put(user(BOB, "bob", null)).put(user(DAVE, "dave", null)))
                        .toString().getBytes("UTF-8");
            }
            if (adminMode && (p.matches("/guilds/\\d+") && method.equals("PATCH") || p.matches("/guilds/\\d+/(roles|channels)(/\\d+)?")
                    || p.matches("/channels/\\d+") && !method.equals("GET"))) {
                srvCalls.add(rec);
                if (method.equals("DELETE")) { srvCode.set(204); return new byte[0]; }
                return new JSONObject(body.isEmpty() ? "{}" : body).put("id", "940000000000000001").toString().getBytes("UTF-8");
            }
            if (method.equals("POST") && p.matches("/channels/\\d+/messages") && body.contains("badword")) {
                srvCalls.add(rec);
                srvCode.set(400);
                return "{\"code\":200000,\"message\":\"Message was blocked by automod\"}".getBytes("UTF-8");
            }
            return null;
        }

        /** 4.0: friend nicknames, mutuals, server profiles, soundboard, stages, account pages, QR login. */
        volatile boolean finaleMode, mfaOn, harvested;
        final List<String> finCalls = new java.util.concurrent.CopyOnWriteArrayList<>();
        final ThreadLocal<String> mfaAuth = new ThreadLocal<>();
        final ThreadLocal<Integer> finCode = new ThreadLocal<>();
        byte[] twelveApk = new byte[0];
        String twelveSha = "";

        String finCall(String needle) { for (String x : finCalls) if (x.contains(needle)) return x; return null; }

        private byte[] finale(String method, String path, String body) throws Exception {
            finCode.set(200);
            if (!finaleMode) return null;
            String p = path.startsWith("/api/v9") ? path.substring(7) : path;
            String q = p.split("\\?")[0];
            if (p.startsWith("/avatar-decoration-presets/")) { finCalls.add("deco " + p); return png; }
            if (q.startsWith("/guilds/") && q.contains("/users/") && q.contains("/avatars/") && !path.startsWith("/api/")) { finCalls.add("guild avatar " + p); return png; }
            if (p.startsWith("/soundboard-sounds/")) { finCalls.add("sound file " + p); return ogg; }
            if (q.equals("/12cord/update.json")) {
                finCalls.add("12cord page");
                return new JSONObject().put("version", "1.0.0").put("versionCode", 1).put("apk", "12Cord.apk")
                        .put("sha256", twelveSha).put("size", twelveApk.length).toString().getBytes("UTF-8");
            }
            if (q.equals("/12cord/12Cord.apk")) { finCalls.add("12cord apk"); return twelveApk; }
            if (!path.startsWith("/api/")) return null;
            if (q.equals("/user-profile-effects")) {
                return new JSONObject().put("profile_effect_configs", new JSONArray().put(new JSONObject().put("id", "1139323098643333120")
                        .put("title", "Sparkles").put("reducedMotionSrc", "http://127.0.0.1:" + port + "/img.png"))).toString().getBytes("UTF-8");
            }
            if (method.equals("GET") && q.equals("/users/" + ALICE + "/profile")) {
                finCalls.add("GET alice profile " + p);
                JSONObject pj = new JSONObject()
                        .put("user", user(ALICE, "alice", "Alice").put("avatar_decoration_data", new JSONObject().put("asset", "a_5cdeco").put("sku_id", "1")))
                        .put("user_profile", new JSONObject().put("bio", "Retro phone collector").put("pronouns", "she/her")
                                .put("profile_effect", new JSONObject().put("id", "1139323098643333120")))
                        .put("mutual_guilds", new JSONArray().put(new JSONObject().put("id", GUILD)))
                        .put("mutual_friends", new JSONArray().put(user(BOB, "bob", null)))
                        .put("badges", new JSONArray()).put("connected_accounts", new JSONArray());
                if (p.contains("guild_id=")) pj.put("guild_member", new JSONObject().put("avatar", "gav1").put("roles", new JSONArray())
                        .put("joined_at", "2025-01-01T00:00:00+00:00"));
                return pj.toString().getBytes("UTF-8");
            }
            if (method.equals("GET") && q.equals("/users/" + ME + "/profile")) {
                return new JSONObject().put("user", user(ME, "me", "Me"))
                        .put("user_profile", new JSONObject().put("bio", "Main bio").put("pronouns", "they/them"))
                        .put("guild_member", new JSONObject().put("avatar", JSONObject.NULL).put("roles", new JSONArray()))
                        .put("guild_member_profile", new JSONObject().put("pronouns", "").put("bio", ""))
                        .toString().getBytes("UTF-8");
            }
            if (method.equals("PATCH") && (q.equals("/guilds/" + GUILD + "/members/@me") || q.equals("/guilds/" + GUILD + "/profile/@me"))) {
                finCalls.add("PATCH " + q + " " + body);
                return "{}".getBytes("UTF-8");
            }
            if (method.equals("GET") && q.equals("/guilds/" + GUILD + "/soundboard-sounds")) {
                return new JSONObject().put("items", new JSONArray().put(new JSONObject().put("sound_id", "810000000000000001").put("name", "Ding")
                        .put("emoji_name", "🔔").put("guild_id", GUILD).put("volume", 0.8).put("available", true))).toString().getBytes("UTF-8");
            }
            if (method.equals("GET") && q.equals("/soundboard-default-sounds")) {
                return new JSONArray().put(new JSONObject().put("sound_id", "1").put("name", "quack").put("emoji_name", "🦆")
                        .put("volume", 1.0).put("available", true)).toString().getBytes("UTF-8");
            }
            if (method.equals("POST") && q.endsWith("/send-soundboard-sound")) { finCalls.add("POST " + q + " " + body); finCode.set(204); return new byte[0]; }
            if (q.contains("/voice-states/")) { finCalls.add(method + " " + q + " " + body); finCode.set(204); return new byte[0]; }
            // ---- account
            if (q.equals("/users/@me") && method.equals("GET")) {
                return user(ME, "me", "Me").put("email", "me@example.com").put("verified", true).put("mfa_enabled", mfaOn).toString().getBytes("UTF-8");
            }
            if (q.equals("/users/@me") && method.equals("PATCH")) {
                String m = mfaAuth.get();
                finCalls.add("PATCH /users/@me mfa=" + m + " " + body);
                if (m == null) {
                    finCode.set(401);
                    return ("{\"message\":\"Two factor is required for this operation\",\"code\":60003,\"mfa\":{\"ticket\":\"sudo-ticket\","
                            + "\"methods\":[{\"type\":\"totp\",\"backup_codes_allowed\":true},{\"type\":\"password\"}]}}").getBytes("UTF-8");
                }
                return user(ME, "me", "Me").put("token", "token-after-password").toString().getBytes("UTF-8");
            }
            if (q.equals("/mfa/finish")) {
                finCalls.add("POST /mfa/finish " + body);
                if (body.contains("\"data\":\"hunter22\"") && body.contains("sudo-ticket")) return "{\"token\":\"sudo-token-1\"}".getBytes("UTF-8");
                finCode.set(400);
                return "{\"code\":60008,\"message\":\"Invalid two-factor code\"}".getBytes("UTF-8");
            }
            if (q.equals("/users/@me/mfa/totp/enable")) {
                finCalls.add("POST totp/enable " + body);
                if (!body.contains("\"code\":\"123456\"")) { finCode.set(400); return "{\"code\":60008,\"message\":\"Invalid two-factor code\"}".getBytes("UTF-8"); }
                mfaOn = true;
                return ("{\"token\":\"token-after-mfa\",\"backup_codes\":[{\"user_id\":\"" + ME + "\",\"code\":\"abcd1234\",\"consumed\":false},"
                        + "{\"user_id\":\"" + ME + "\",\"code\":\"efgh5678\",\"consumed\":true}]}").getBytes("UTF-8");
            }
            if (q.equals("/users/@me/mfa/totp/disable")) { finCalls.add("POST totp/disable " + body); mfaOn = false; return "{\"token\":\"token-after-mfa-off\"}".getBytes("UTF-8"); }
            if (q.equals("/users/@me/connections")) {
                return new JSONArray()
                        .put(new JSONObject().put("type", "github").put("id", "1").put("name", "me-dev").put("visibility", 1).put("verified", true))
                        .put(new JSONObject().put("type", "spotify").put("id", "sp1").put("name", "Me").put("visibility", 0).put("show_activity", true))
                        .toString().getBytes("UTF-8");
            }
            if (q.startsWith("/users/@me/connections/")) { finCalls.add(method + " " + q + " " + body); if (method.equals("DELETE")) { finCode.set(204); return new byte[0]; } return "{}".getBytes("UTF-8"); }
            if (q.equals("/oauth2/tokens")) {
                return new JSONArray().put(new JSONObject().put("id", "880000000000000001").put("scopes", new JSONArray().put("identify").put("guilds"))
                        .put("application", new JSONObject().put("id", "870000000000000001").put("name", "Statbot"))).toString().getBytes("UTF-8");
            }
            if (q.startsWith("/oauth2/tokens/")) { finCalls.add(method + " " + q); finCode.set(204); return new byte[0]; }
            if (q.equals("/auth/sessions")) {
                return new JSONObject().put("user_sessions", new JSONArray()
                        .put(new JSONObject().put("id_hash", "hashA").put("approx_last_used_time", "2026-12-10T10:00:00.000000+00:00")
                                .put("client_info", new JSONObject().put("os", "Windows").put("platform", "Chrome").put("location", "Madrid, Spain")))
                        .put(new JSONObject().put("id_hash", "hashB").put("approx_last_used_time", "2026-12-11T10:00:00.000000+00:00")
                                .put("client_info", new JSONObject().put("os", "Android").put("platform", "Discord Android").put("location", "Lisbon, Portugal"))))
                        .toString().getBytes("UTF-8");
            }
            if (q.equals("/auth/sessions/logout")) { finCalls.add("POST /auth/sessions/logout " + body); finCode.set(204); return new byte[0]; }
            if (q.equals("/users/@me/consent")) {
                if (method.equals("POST")) { finCalls.add("POST consent " + body); return "{}".getBytes("UTF-8"); }
                return "{\"usage_statistics\":{\"consented\":true},\"personalization\":{\"consented\":false}}".getBytes("UTF-8");
            }
            if (q.equals("/users/@me/harvest")) {
                if (method.equals("POST")) { finCalls.add("POST harvest"); harvested = true; }
                if (!harvested) return "null".getBytes("UTF-8");
                return ("{\"harvest_id\":\"1\",\"user_id\":\"" + ME + "\",\"status\":1,\"created_at\":\"" + com.fivecord.Reminders.iso(System.currentTimeMillis() - 60000)
                        + "\",\"completed_at\":null}").getBytes("UTF-8");
            }
            if (q.equals("/users/@me/remote-auth/login")) {
                finCalls.add("POST remote-auth/login " + body);
                return new JSONObject().put("encrypted_token", MockRemoteAuth.enc(MockRemoteAuth.lastKey, "qr-token-abc".getBytes("UTF-8")))
                        .toString().getBytes("UTF-8");
            }
            return null;
        }

        private void respond(OutputStream out, String method, String path, String body) throws Exception {
            android.util.Log.i("5Cord/Mock", method + " " + path);
            byte[] data;
            String type = "application/json";
            int code = 200;
            if (dropMessages && method.equals("GET") && path.contains("/messages")) { curSock.get().close(); return; }
            if (path.startsWith("/img.png")) { data = png; type = "image/png"; }
            else if (path.startsWith("/voice.ogg")) { data = ogg; type = "audio/ogg"; }
            else if (path.startsWith("/extra.mov")) { data = extra; type = "video/quicktime"; }
            else if (path.startsWith("/codecs/")) {
                codecHits.incrementAndGet();
                java.io.File f = new java.io.File("/data/local/tmp/" + path.substring(8));
                if (!f.isFile()) { data = "{}".getBytes(); code = 404; }
                else {
                    data = new byte[(int) f.length()];
                    java.io.DataInputStream din = new java.io.DataInputStream(new java.io.FileInputStream(f));
                    din.readFully(data);
                    din.close();
                    if (codecDamaged) data[data.length / 2] ^= 1;
                    type = "application/zip";
                }
            }
            else if (path.startsWith("/video.mp4")) {
                if (path.contains("format=jpeg")) { data = png; type = "image/png"; } else { data = mp4; type = "video/mp4"; }
            }
            else if (method.equals("POST") && path.endsWith("/attachments") && path.contains("/channels/")) {
                voiceSlot = body;
                data = ("{\"attachments\":[{\"id\":0,\"upload_url\":\"http://127.0.0.1:" + port + "/upload/voice?sig=x\",\"upload_filename\":\"uploads/voice-message.ogg\"}]}").getBytes("UTF-8");
            }
            else if (method.equals("PUT") && path.startsWith("/upload/")) { voiceFile = rawBody.get(); data = new byte[0]; }
            else if (path.contains("/call/ring") || path.contains("/call/stop-ringing")) {
                callCalls.add(path.substring(path.indexOf("/call/")) + " " + body);
                code = 204; data = new byte[0];
            }
            else if ((data = finale(method, path, body)) != null) code = finCode.get();
            else if ((data = servers(method, path, body)) != null) code = srvCode.get();
            else if (path.endsWith("/interactions")) { interactions.add(uploadPayload); code = 204; data = new byte[0]; }
            else if (path.contains("/application-command-index")) {
                if (path.contains("/guilds/")) {
                    data = ("{\"applications\":[{\"id\":\"700000000000000001\",\"name\":\"DiceBot\"}],\"application_commands\":["
                            + "{\"id\":\"710000000000000001\",\"application_id\":\"700000000000000001\",\"version\":\"720000000000000001\",\"type\":1,"
                            + "\"name\":\"roll\",\"description\":\"Roll a die\",\"options\":[{\"type\":4,\"name\":\"sides\",\"description\":\"How many sides\",\"required\":true},"
                            + "{\"type\":5,\"name\":\"secret\",\"description\":\"Only you see it\"}]},"
                            // 4.0: an autocomplete option, an attachment option, a user command and a message command
                            + "{\"id\":\"710000000000000002\",\"application_id\":\"700000000000000001\",\"version\":\"720000000000000002\",\"type\":1,"
                            + "\"name\":\"pick\",\"description\":\"Pick a phone\",\"options\":[{\"type\":3,\"name\":\"phone\",\"description\":\"Which phone\",\"required\":true,\"autocomplete\":true}]},"
                            + "{\"id\":\"710000000000000003\",\"application_id\":\"700000000000000001\",\"version\":\"720000000000000003\",\"type\":1,"
                            + "\"name\":\"upload\",\"description\":\"Share a spec sheet\",\"options\":[{\"type\":11,\"name\":\"file\",\"description\":\"The file\",\"required\":true},"
                            + "{\"type\":3,\"name\":\"note\",\"description\":\"A note\"}]},"
                            + "{\"id\":\"710000000000000004\",\"application_id\":\"700000000000000001\",\"version\":\"720000000000000004\",\"type\":2,\"name\":\"High five\",\"description\":\"\"},"
                            + "{\"id\":\"710000000000000005\",\"application_id\":\"700000000000000001\",\"version\":\"720000000000000005\",\"type\":3,\"name\":\"Translate\",\"description\":\"\"}"
                            + "]}").getBytes("UTF-8");
                } else data = "{\"applications\":[],\"application_commands\":[]}".getBytes("UTF-8");
            }
            else if (path.startsWith("/api/v9/gifs/")) {
                JSONArray gs = new JSONArray();
                for (int i = 0; i < 6; i++) gs.put(new JSONObject().put("url", "https://tenor.com/view/cat-" + i).put("src", "http://127.0.0.1:" + port + "/img.png")
                        .put("preview", "http://127.0.0.1:" + port + "/img.png").put("width", 300).put("height", 200 + i * 20));
                data = gs.toString().getBytes("UTF-8");
            }
            else if (path.contains("/auth/")) {
                authCalls.add(method + " " + path + " " + body);
                if (path.endsWith("/auth/login") && body.contains("bad@")) {
                    code = 400;
                    data = "{\"code\":50035,\"message\":\"Invalid Form Body\",\"errors\":{\"login\":{\"_errors\":[{\"code\":\"INVALID_LOGIN\",\"message\":\"Login or password is invalid.\"}]}}}".getBytes("UTF-8");
                } else if (path.endsWith("/auth/login") && body.contains("captcha@")) {
                    code = 400;
                    data = "{\"captcha_key\":[\"captcha-required\"],\"captcha_sitekey\":\"x\",\"captcha_service\":\"hcaptcha\"}".getBytes("UTF-8");
                } else if (path.endsWith("/auth/login")) {
                    data = "{\"user_id\":\"100000000000000001\",\"mfa\":true,\"sms\":true,\"totp\":true,\"backup\":false,\"ticket\":\"ticket-1\",\"token\":null}".getBytes("UTF-8");
                } else if (path.endsWith("/auth/mfa/sms/send")) {
                    data = "{\"phone\":\"+*******1234\"}".getBytes("UTF-8");
                } else if (path.contains("/auth/mfa/") && body.contains("\"123456\"") && body.contains("ticket-1")) {
                    data = "{\"token\":\"mfa-token-0123456789abcdef\",\"user_settings\":{}}".getBytes("UTF-8");
                } else {
                    code = 400;
                    data = "{\"code\":60008,\"message\":\"Invalid two-factor code\"}".getBytes("UTF-8");
                }
            }
            else if (path.endsWith("/users/@me") && method.equals("GET")) {
                String a = curAuth.get();
                data = (a != null && a.startsWith("second-") ? user(ALICE, "alice", "Alice") : user(ME, "me", "Me")).toString().getBytes("UTF-8");
            }
            else if (path.endsWith("/users/@me/settings")) { settingsPatches.add(method + " " + body); data = "{}".getBytes("UTF-8"); }
            else if (path.contains("/users/@me/relationships")) {
                relCalls.add(method + " " + path + " " + body);
                if (body != null && body.contains("nobody")) { code = 400; data = "{\"message\":\"Unknown user\",\"code\":80004}".getBytes("UTF-8"); }
                else { code = 204; data = new byte[0]; }
            }
            else if (path.startsWith("/avatars/") || path.startsWith("/embed/avatars/")) {
                avatarHits.incrementAndGet();
                if (path.startsWith("/avatars/" + ALICE + "/a1b2c3d4.png")) customAvatar = true;
                data = png; type = "image/png";
            }
            else if (path.startsWith("/badge-icons/")) { data = png; type = "image/png"; }
            else if (path.contains("/message-requests/supplemental-data")) {
                previewHits.incrementAndGet();
                data = new JSONArray().put(new JSONObject().put("channel_id", "300000000000000061")
                        .put("message_preview", msg("400000000000000900", "100000000000000061", "hey, I found your S4 listing. still selling?", null).put("channel_id", "300000000000000061")))
                        .toString().getBytes("UTF-8");
            }
            else if (path.contains("/users/@me/saved-messages")) {
                savedCalls.add(method + " " + path + " " + body);
                if (method.equals("GET")) {
                    JSONArray res = new JSONArray();
                    if (savedId != null) res.put(new JSONObject()
                            .put("message", msg(savedId, BOB, "remember to charge the S4", null).put("channel_id", GENERAL).put("guild_id", GUILD))
                            .put("save_data", new JSONObject().put("channel_id", GENERAL).put("message_id", savedId).put("guild_id", GUILD)
                                    .put("saved_at", "2026-12-09T10:00:00+00:00").put("due_at", com.fivecord.Reminders.iso(System.currentTimeMillis() + 3600000))));
                    data = new JSONObject().put("results", res).toString().getBytes("UTF-8");
                } else if (method.equals("PUT")) {
                    String[] seg = path.split("\\?")[0].split("/");
                    savedId = seg[seg.length - 1];
                    data = "{}".getBytes("UTF-8");
                } else { savedId = null; code = 204; data = new byte[0]; }
            }
            else if (path.startsWith("/emojis/") || path.startsWith("/stickers/")) { emojiHits.incrementAndGet(); data = png; type = "image/png"; }
            else if (path.contains("/reactions/")) {
                reactionCalls.add(method + " " + path);
                if (method.equals("GET")) data = new JSONArray().put(user(BOB, "bob", null)).put(user(ME, "me", "Me")).toString().getBytes("UTF-8");
                else { code = 204; data = new byte[0]; }
            }
            else if (path.contains("/profile")) {
                profileHits.incrementAndGet();
                JSONObject pj;
                pj = new JSONObject().put("user", user(ALICE, "alice", "Alice").put("accent_color", 0xE67E22).put("bio", "old bio"))
                        .put("user_profile", new JSONObject().put("bio", "Retro phone collector. **Galaxy S4** forever \uD83D\uDCF1\nhttps://example.com").put("pronouns", "she/her")
                                .put("theme_colors", new JSONArray().put(0x5B2C83).put(0x1F6F8B)))
                        .put("mutual_guilds", new JSONArray().put(new JSONObject().put("id", GUILD)))
                        .put("badges", new JSONArray()
                                .put(new JSONObject().put("id", "premium").put("description", "Subscriber since Jan 1, 2020").put("icon", "2ba85e8026a8614b640c2837bcdfe21b"))
                                .put(new JSONObject().put("id", "hypesquad_house_1").put("description", "HypeSquad Bravery").put("icon", "8a88d63823d8a71cd5e390baa45efa02")))
                        .put("connected_accounts", new JSONArray()
                                .put(new JSONObject().put("type", "github").put("id", "1").put("name", "alice-dev").put("verified", true))
                                .put(new JSONObject().put("type", "steam").put("id", "76561198000000000").put("name", "AliceS4").put("verified", false)));
                if (!profileTheme) pj.getJSONObject("user_profile").remove("theme_colors");
                data = pj.toString().getBytes("UTF-8");
            }
            else if (path.contains("/threads/search")) {
                JSONObject t1 = threadJson("300000000000000032", FORUM, "Battery drains overnight?", 14).put("applied_tags", new JSONArray().put("800000000000000001"));
                JSONObject t2 = threadJson("300000000000000033", FORUM, "Best custom ROM for the S4", 3);
                JSONArray first = new JSONArray()
                        .put(msg("300000000000000032", ALICE, "Mine drops 30% at night, any ideas?", null).put("channel_id", "300000000000000032"))
                        .put(msg("300000000000000033", BOB, "LineageOS or stock?", null).put("channel_id", "300000000000000033"));
                data = new JSONObject().put("threads", new JSONArray().put(t1).put(t2))
                        .put("members", new JSONArray().put(new JSONObject().put("id", "300000000000000032").put("user_id", ME)))
                        .put("first_messages", first).put("has_more", false).put("total_results", 2).toString().getBytes("UTF-8");
            }
            else if (method.equals("POST") && path.endsWith("/threads")) {
                createdThread = body;
                data = threadJson(NEW_POST, FORUM, new JSONObject(body).optString("name"), 1).toString().getBytes("UTF-8");
            }
            else if (path.contains("/thread-members/@me")) { threadMembership.add(method); code = 204; data = new byte[0]; }
            else if (path.contains("/typing")) { typingHits.incrementAndGet(); code = 204; data = new byte[0]; }
            else if (path.endsWith("/pins")) {
                data = new JSONArray().put(msg("400000000000000005", ALICE, "Pinned: the rules live in **#announcements**", null).put("pinned", true))
                        .toString().getBytes("UTF-8");
            }
            else if (path.contains("/messages/search")) {
                lastSearch = path;
                if (searchHits.incrementAndGet() == 1) {
                    code = 202; // still indexing
                    data = "{\"message\":\"Index not yet available. Try again later\",\"code\":110000,\"retry_after\":1}".getBytes("UTF-8");
                } else {
                    JSONArray res = new JSONArray()
                            .put(new JSONArray().put(msg("400000000000000003", BOB, "the S4 battery lasts forever", null).put("hit", true)))
                            .put(new JSONArray().put(msg("400000000000000007", ALICE, "my S4 still works", null).put("hit", true)));
                    data = new JSONObject().put("total_results", 2).put("messages", res).toString().getBytes("UTF-8");
                }
            }
            else if (path.endsWith("/sticker-packs")) data = "{\"sticker_packs\":[]}".getBytes("UTF-8");
            else if (path.startsWith("/api/v9/invites/") || path.contains("/polls/") || path.contains("/recipients/")
                    || path.contains("/users/@me/notes/") || path.contains("/users/@me/guilds/") || path.contains("/read-states/")
                    || path.contains("/users/@me/mentions")) {
                v3Calls.add(method + " " + path + " " + body);
                if (path.contains("/invites/")) {
                    data = new JSONObject().put("code", "retro").put("type", 0)
                            .put("guild", new JSONObject().put("id", "200000000000000005").put("name", "Retro Phones Hub"))
                            .put("channel", new JSONObject().put("id", "300000000000000050").put("name", "lobby").put("type", 0))
                            .put("approximate_member_count", 1234).put("approximate_presence_count", 321)
                            .toString().getBytes("UTF-8");
                } else if (path.contains("/users/@me/mentions")) {
                    data = new JSONArray()
                            .put(msg("400000000000000061", ALICE, "<@" + ME + "> are you coming tonight?", null).put("channel_id", GENERAL).put("guild_id", GUILD))
                            .put(msg("400000000000000062", BOB, "hey <@" + ME + "> check the pins", null).put("channel_id", RANDOM).put("guild_id", GUILD))
                            .toString().getBytes("UTF-8");
                } else if (path.contains("/notes/") && method.equals("GET")) {
                    code = 404; data = "{\"message\":\"Unknown User\",\"code\":10013}".getBytes("UTF-8");
                } else if (path.contains("/read-states/")) {
                    acked = true; data = "{}".getBytes("UTF-8");
                } else if (path.contains("/users/@me/guilds/")) {
                    data = "{}".getBytes("UTF-8");
                } else { code = 204; data = new byte[0]; }
            }
            else if (path.contains("/ack")) { acked = true; data = "{\"token\":null}".getBytes("UTF-8"); }
            else if (method.equals("GET") && path.contains("/messages")) {
                hits.incrementAndGet();
                JSONArray arr = new JSONArray();
                if (path.contains("after=")) {
                    // after a jump into old history: one full page of newer messages, then nothing
                    if (path.contains("after=40000000000000000")) {
                        for (int i = 59; i >= 10; i--) arr.put(msg(String.format("4000000000000000%02d", i), i % 2 == 0 ? ALICE : BOB, "Newer message #" + i, null));
                    }
                } else if (path.contains("around=")) {
                    aroundRequested = true;
                    for (int i = 9; i >= 0; i--) arr.put(msg(String.format("4000000000000000%02d", i), i % 2 == 0 ? ALICE : BOB, "Older message #" + i, null));
                } else if (path.contains("before=")) {
                    olderRequested = true;
                    for (int i = 9; i >= 0; i--) arr.put(msg(String.format("4000000000000000%02d", i), i % 2 == 0 ? ALICE : BOB, "Older message #" + i, null));
                } else {
                    List<JSONObject> l = page();
                    if (parityPage) {
                        for (int k = 0; k < 9; k++) l.remove(l.size() - 1);
                        JSONObject bot = new JSONObject().put("id", "700000000000000001").put("username", "DiceBot").put("discriminator", "0").put("bot", true);
                        JSONArray rows = new JSONArray()
                                .put(new JSONObject().put("type", 1).put("components", new JSONArray()
                                        .put(new JSONObject().put("type", 2).put("style", 1).put("label", "Roll").put("custom_id", "roll")
                                                .put("emoji", new JSONObject().put("name", "🎲")))
                                        .put(new JSONObject().put("type", 2).put("style", 4).put("label", "Reset").put("custom_id", "reset"))
                                        .put(new JSONObject().put("type", 2).put("style", 5).put("label", "Docs").put("url", "https://example.com"))))
                                .put(new JSONObject().put("type", 1).put("components", new JSONArray()
                                        .put(new JSONObject().put("type", 3).put("custom_id", "size").put("placeholder", "Pick a size")
                                                .put("options", new JSONArray()
                                                        .put(new JSONObject().put("label", "Small").put("value", "s"))
                                                        .put(new JSONObject().put("label", "Medium").put("value", "m").put("description", "The usual"))
                                                        .put(new JSONObject().put("label", "Large").put("value", "l"))))));
                        l.add(msg("400000000000000052", BOB, "Pick something:", new JSONObject().put("author", bot)
                                .put("application_id", "700000000000000001").put("components", rows)
                                .put("interaction", new JSONObject().put("name", "menu").put("user", user(ME, "me", "Me")))));
                        l.add(msg("400000000000000053", ALICE, "-# this line is small print\n- first point\n- second point\n  - nested\n1. numbered", null));
                        l.add(msg("400000000000000054", ALICE, "ok", null));
                        JSONArray v2 = new JSONArray().put(new JSONObject().put("type", 17).put("accent_color", 0x5865F2).put("components", new JSONArray()
                                .put(new JSONObject().put("type", 10).put("content", "## Server stats\n-# updated just now"))
                                .put(new JSONObject().put("type", 14).put("divider", true))
                                .put(new JSONObject().put("type", 9).put("components", new JSONArray()
                                        .put(new JSONObject().put("type", 10).put("content", "**42** members online")))
                                        .put("accessory", new JSONObject().put("type", 2).put("style", 2).put("label", "Refresh").put("custom_id", "refresh")))
                                .put(new JSONObject().put("type", 12).put("items", new JSONArray()
                                        .put(new JSONObject().put("media", new JSONObject().put("url", "http://127.0.0.1:" + port + "/img.png")))))));
                        l.add(msg("400000000000000055", BOB, "", new JSONObject().put("author", bot).put("application_id", "700000000000000001")
                                .put("flags", 1 << 15).put("components", v2)));
                        l.add(msg("400000000000000056", BOB, "You rolled a **4**", new JSONObject().put("author", bot).put("flags", 64)
                                .put("application_id", "700000000000000001")
                                .put("interaction_metadata", new JSONObject().put("type", 2).put("user", user(ME, "me", "Me")))
                                .put("interaction", new JSONObject().put("name", "roll").put("user", user(ME, "me", "Me")))));
                        l.add(msg("400000000000000057", BOB, "you can't see me", new JSONObject().put("author", user(EVE, "eve", null))));
                        l.add(msg("400000000000000058", BOB, "still blocked", new JSONObject().put("author", user(EVE, "eve", null))));
                        l.add(msg("400000000000000059", ALICE, "listen to this", null));
                        JSONObject vm = new JSONObject().put("id", "500000000000000088").put("filename", "voice-message.ogg")
                                .put("url", "http://127.0.0.1:PORT/voice.ogg").put("content_type", "audio/ogg").put("size", 11952)
                                .put("duration_secs", 3.0).put("waveform", "AAgQGCAoMDg/R09XX2dvd3+Hj5efp6+3v8fP19/n7/f/9+/n39fPx7+3r6efl4+Hf3dvZ19XT0c/ODAoIBgQCAA=");
                        l.add(msg("400000000000000060", ALICE, "", new JSONObject().put("flags", 1 << 13).put("attachments", new JSONArray().put(vm))));
                    }
                    if (page34) {
                        for (int k = 0; k < 3; k++) l.remove(l.size() - 1);
                        JSONObject pic = new JSONObject().put("id", "500000000000000091").put("filename", "photo.png")
                                .put("url", "http://127.0.0.1:PORT/img.png").put("proxy_url", "http://127.0.0.1:PORT/img.png")
                                .put("content_type", "image/png").put("width", 600).put("height", 400).put("size", 20480);
                        l.add(msg("400000000000000058", ALICE, "look", new JSONObject().put("attachments", new JSONArray().put(pic))));
                        JSONObject vid = new JSONObject().put("id", "500000000000000092").put("filename", "clip.mp4")
                                .put("url", "http://127.0.0.1:PORT/video.mp4").put("proxy_url", "http://127.0.0.1:PORT/video.mp4")
                                .put("content_type", "video/mp4").put("width", 320).put("height", 240).put("size", 24122);
                        l.add(msg("400000000000000059", BOB, "", new JSONObject().put("attachments", new JSONArray().put(vid))));
                    }
                    if (page37) {
                        for (int k = 0; k < 4; k++) l.remove(l.size() - 1);
                        JSONObject pic = new JSONObject().put("id", "500000000000000371").put("filename", "cat.png")
                                .put("url", "http://127.0.0.1:PORT/img.png").put("proxy_url", "http://127.0.0.1:PORT/img.png")
                                .put("content_type", "image/png").put("width", 600).put("height", 400).put("size", 20480)
                                .put("description", "A grey cat asleep on a Galaxy S4");
                        l.add(msg("400000000000000371", ALICE, "alt text", new JSONObject().put("attachments", new JSONArray().put(pic))));
                        JSONObject vid = new JSONObject().put("id", "500000000000000372").put("filename", "ending.mp4").put("flags", 8)
                                .put("url", "http://127.0.0.1:PORT/video.mp4").put("proxy_url", "http://127.0.0.1:PORT/video.mp4")
                                .put("content_type", "video/mp4").put("width", 320).put("height", 240).put("size", 24122);
                        JSONObject file = new JSONObject().put("id", "500000000000000373").put("filename", "SPOILER_plot.txt")
                                .put("url", "http://127.0.0.1:PORT/plot.txt").put("content_type", "text/plain").put("size", 120);
                        l.add(msg("400000000000000372", BOB, "spoilers", new JSONObject().put("attachments", new JSONArray().put(vid).put(file))));
                        JSONObject clip = new JSONObject().put("id", "500000000000000374").put("filename", "clip.mp4").put("flags", 1)
                                .put("title", "Clutch ace").put("clip_participants", new JSONArray()
                                        .put(new JSONObject().put("id", "1").put("username", "alice").put("global_name", "Alice"))
                                        .put(new JSONObject().put("id", "2").put("username", "bob")))
                                .put("url", "http://127.0.0.1:PORT/video.mp4").put("proxy_url", "http://127.0.0.1:PORT/video.mp4")
                                .put("content_type", "video/mp4").put("width", 320).put("height", 240).put("size", 24122);
                        l.add(msg("400000000000000374", ALICE, "", new JSONObject().put("attachments", new JSONArray().put(clip))));
                    }
                    if (callPage) {
                        for (int k = 0; k < 3; k++) l.remove(l.size() - 1);
                        long now = System.currentTimeMillis();
                        java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'+00:00'", java.util.Locale.US);
                        iso.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                        long t1 = now - 3 * 3600000L, t2 = now - 3600000L, t3 = now - 120000L;
                        l.add(msg(sf(t1), ALICE, "", new JSONObject().put("type", 3).put("channel_id", DM).put("guild_id", JSONObject.NULL)
                                .put("call", new JSONObject().put("participants", new JSONArray().put(ALICE).put(ME))
                                        .put("ended_timestamp", iso.format(new java.util.Date(t1 + 25 * 60000L))))));
                        l.add(msg(sf(t2), ALICE, "", new JSONObject().put("type", 3).put("channel_id", DM).put("guild_id", JSONObject.NULL)
                                .put("call", new JSONObject().put("participants", new JSONArray().put(ALICE))
                                        .put("ended_timestamp", iso.format(new java.util.Date(t2 + 30000L))))));
                        l.add(msg(sf(t3), ALICE, "", new JSONObject().put("type", 3).put("channel_id", DM).put("guild_id", JSONObject.NULL)
                                .put("call", new JSONObject().put("participants", new JSONArray().put(ALICE)).put("ended_timestamp", JSONObject.NULL))));
                    }
                    if (autoModPage) {
                        l.remove(l.size() - 1);
                        JSONObject em = new JSONObject().put("type", "auto_moderation_message").put("description", "buy cheap phones at spam.example")
                                .put("fields", new JSONArray()
                                        .put(new JSONObject().put("name", "rule_name").put("value", "No spam links"))
                                        .put(new JSONObject().put("name", "channel_id").put("value", GENERAL))
                                        .put(new JSONObject().put("name", "keyword").put("value", "spam.example"))
                                        .put(new JSONObject().put("name", "decision_outcome").put("value", "blocked")));
                        l.add(msg("400000000000000060", BOB, "", new JSONObject().put("type", 24).put("embeds", new JSONArray().put(em))));
                    }
                    if (v3Page) {
                        for (int k = 0; k < 3; k++) l.remove(l.size() - 1);
                        long exp = System.currentTimeMillis() + 20 * 3600000L;
                        String expiry = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US) {{
                            setTimeZone(java.util.TimeZone.getTimeZone("UTC")); }}.format(new java.util.Date(exp));
                        JSONObject poll = new JSONObject().put("question", new JSONObject().put("text", "Best Galaxy ever?"))
                                .put("answers", new JSONArray()
                                        .put(new JSONObject().put("answer_id", 1).put("poll_media", new JSONObject().put("text", "Galaxy S4")))
                                        .put(new JSONObject().put("answer_id", 2).put("poll_media", new JSONObject().put("text", "Galaxy S3")))
                                        .put(new JSONObject().put("answer_id", 3).put("poll_media", new JSONObject().put("text", "Galaxy Note 3"))))
                                .put("expiry", expiry).put("allow_multiselect", false).put("layout_type", 1)
                                .put("results", new JSONObject().put("is_finalized", false).put("answer_counts", new JSONArray()
                                        .put(new JSONObject().put("id", 1).put("count", 5).put("me_voted", false))
                                        .put(new JSONObject().put("id", 2).put("count", 2).put("me_voted", false))));
                        l.add(msg("400000000000000058", ALICE, "", new JSONObject().put("poll", poll)));
                        l.add(msg("400000000000000059", BOB, "join us! https://discord.gg/retro", null));
                        JSONObject sp = new JSONObject().put("id", "500000000000000077").put("filename", "SPOILER_ending.png")
                                .put("url", "http://127.0.0.1:PORT/img.png").put("proxy_url", "http://127.0.0.1:PORT/img.png")
                                .put("content_type", "image/png").put("width", 600).put("height", 400).put("size", 20480);
                        l.add(msg("400000000000000060", ALICE, "no peeking", new JSONObject().put("attachments", new JSONArray().put(sp))));
                    }
                    for (int i = l.size() - 1; i >= 0; i--) arr.put(l.get(i));
                }
                data = arr.toString().replace("PORT", String.valueOf(port)).getBytes("UTF-8");
            } else if (method.equals("POST") && path.endsWith("/messages")) {
                JSONObject b;
                JSONObject m;
                if (uploadPayload != null && body.contains("payload_json")) {
                    b = new JSONObject(uploadPayload);
                    m = msg("400000000000009001", ME, b.getString("content"), null);
                    JSONObject att = new JSONObject().put("id", "500000000000000009").put("filename", uploadName)
                            .put("url", "http://127.0.0.1:" + port + "/img.png").put("proxy_url", "http://127.0.0.1:" + port + "/img.png")
                            .put("content_type", uploadType).put("width", 600).put("height", 400).put("size", uploadedFile.length);
                    m.put("attachments", new JSONArray().put(att));
                } else {
                    posted = body;
                    b = new JSONObject(body);
                    if ((b.optInt("flags") & 8192) != 0) voicePost = body;
                    m = msg("400000000000009000", ME, b.getString("content"), null);
                    if ((b.optInt("flags") & 8192) != 0) {
                        JSONObject a0 = b.getJSONArray("attachments").getJSONObject(0);
                        m.put("flags", 8192).put("attachments", new JSONArray().put(new JSONObject().put("id", "500000000000000093")
                                .put("filename", "voice-message.ogg").put("url", "http://127.0.0.1:" + port + "/voice.ogg")
                                .put("content_type", "audio/ogg").put("size", 9000).put("duration_secs", a0.getDouble("duration_secs"))
                                .put("waveform", a0.getString("waveform"))));
                    }
                }
                m.put("nonce", b.optString("nonce"));
                data = m.toString().getBytes("UTF-8");
            } else { code = 404; data = "{\"message\":\"404\",\"code\":0}".getBytes("UTF-8"); }
            String head = "HTTP/1.1 " + code + " OK\r\nContent-Type: " + type + "\r\nContent-Length: " + data.length
                    + "\r\nX-RateLimit-Bucket: test\r\nX-RateLimit-Remaining: 4\r\nX-RateLimit-Reset-After: 1.0\r\n\r\n";
            out.write(head.getBytes("UTF-8"));
            out.write(data);
            out.flush();
        }

        /** 50 messages (oldest first) so the client thinks there is older history. */
        static List<JSONObject> page() throws Exception {
            List<JSONObject> l = new ArrayList<>();
            int id = 11;
            for (; id < 39; id++) l.add(msg(String.format("4000000000000000%02d", id), id % 3 == 0 ? BOB : ALICE, "Filler message number " + id, null));
            List<String> s = samples();
            for (int i = 0; i < s.size() - 1; i++) l.add(msg(String.format("4000000000000000%02d", id++), i % 2 == 0 ? ALICE : ME, s.get(i), null));
            JSONObject ref = msg("400000000000000011", ALICE, "Filler message number 11", null);
            l.add(msg(String.format("4000000000000000%02d", id++), BOB, "Replying to Alice!",
                    new JSONObject().put("type", 19).put("referenced_message", ref)));
            l.add(msg(String.format("4000000000000000%02d", id++), ALICE, "This one was edited",
                    new JSONObject().put("edited_timestamp", "2026-12-08T01:00:00.000000+00:00")
                            .put("member", new JSONObject().put("roles", new JSONArray().put(ROLE_MOD)).put("nick", "Alice (mod)"))));
            JSONObject att = new JSONObject().put("id", "500000000000000001").put("filename", "photo.png")
                    .put("url", "http://127.0.0.1:PORT/img.png").put("proxy_url", "http://127.0.0.1:PORT/img.png")
                    .put("content_type", "image/png").put("width", 600).put("height", 400).put("size", 20480);
            l.add(msg(String.format("4000000000000000%02d", id++), BOB, "Look at this photo",
                    new JSONObject().put("attachments", new JSONArray().put(att))));
            JSONObject file = new JSONObject().put("id", "500000000000000002").put("filename", "notes.pdf")
                    .put("url", "https://cdn.discordapp.com/attachments/1/2/notes.pdf").put("size", 1048576);
            l.add(msg(String.format("4000000000000000%02d", id++), ALICE, "",
                    new JSONObject().put("attachments", new JSONArray().put(file))));
            l.add(msg(String.format("4000000000000000%02d", id++), BOB, "", new JSONObject().put("type", 7)));
            // rich content: bot embed with reactions, Tenor GIF link, custom + jumbo emoji, sticker
            JSONObject embed = new JSONObject().put("type", "rich").put("title", "Server status")
                    .put("url", "https://example.com/status").put("color", 0x57F287)
                    .put("description", "All systems **operational**. See <#" + RANDOM + "> for details.")
                    .put("author", new JSONObject().put("name", "Status Bot"))
                    .put("thumbnail", new JSONObject().put("url", "http://127.0.0.1:PORT/img.png").put("proxy_url", "http://127.0.0.1:PORT/img.png").put("width", 600).put("height", 400))
                    .put("fields", new JSONArray()
                            .put(new JSONObject().put("name", "Uptime").put("value", "99.98%").put("inline", true))
                            .put(new JSONObject().put("name", "Latency").put("value", "42 ms").put("inline", true))
                            .put(new JSONObject().put("name", "Note").put("value", "Maintenance on *Sunday*").put("inline", false)))
                    .put("footer", new JSONObject().put("text", "Updated")).put("timestamp", "2026-12-08T01:00:00.000000+00:00");
            JSONArray reacts = new JSONArray()
                    .put(new JSONObject().put("emoji", new JSONObject().put("name", "\uD83D\uDC4D")).put("count", 3).put("me", true))
                    .put(new JSONObject().put("emoji", new JSONObject().put("id", PEPE).put("name", "pepe")).put("count", 1).put("me", false));
            assertEquals(RICH, String.format("4000000000000000%02d", id++));
            l.add(msg(RICH, BOB, "", new JSONObject().put("embeds", new JSONArray().put(embed)).put("reactions", reacts)));
            String tenor = "https://tenor.com/view/cat-dance-123";
            JSONObject gifv = new JSONObject().put("type", "gifv").put("url", tenor)
                    .put("thumbnail", new JSONObject().put("url", "http://127.0.0.1:PORT/img.png").put("proxy_url", "http://127.0.0.1:PORT/img.png").put("width", 600).put("height", 400))
                    .put("video", new JSONObject().put("url", "http://127.0.0.1:PORT/gif.mp4"));
            l.add(msg(String.format("4000000000000000%02d", id++), ALICE, tenor, new JSONObject().put("embeds", new JSONArray().put(gifv))));
            l.add(msg(String.format("4000000000000000%02d", id++), BOB, "nice <:pepe:" + PEPE + "> work", null));
            l.add(msg(String.format("4000000000000000%02d", id++), BOB, "<:pepe:" + PEPE + "> \uD83C\uDF89", null));
            l.add(msg(String.format("4000000000000000%02d", id++), ALICE, "", new JSONObject().put("sticker_items",
                    new JSONArray().put(new JSONObject().put("id", "700000000000000001").put("name", "Wave").put("format_type", 1)))));
            while (l.size() < 50) l.add(msg(String.format("4000000000000000%02d", id++), ME, "Last few messages " + id, null));
            return l;
        }
    }
}
