package com.fivecord.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.util.Icons;
import com.fivecord.model.Attachment;
import com.fivecord.model.Embed;
import com.fivecord.model.Message;
import com.fivecord.model.Reaction;
import com.fivecord.model.Sticker;
import com.fivecord.util.EmojiSpan;
import com.fivecord.util.LinkTouch;
import com.fivecord.util.Net;
import com.fivecord.util.anim.AnimLoader;
import com.fivecord.util.anim.VideoLoop;
import com.fivecord.util.Markdown;
import com.fivecord.util.TimeFmt;

/**
 * Builds the parts of a message row below the text: attachments, GIFs, rich
 * embeds, stickers and reaction chips. Views are rebuilt per bind (rows are
 * few and these parts are usually small).
 */
final class MessageExtras {
    interface ReactionHandler {
        void toggle(Message m, Reaction r);
        void showWho(Message m, Reaction r);
        void addReaction(Message m);
        void addSuperReaction(Message m);
    }

    private final Activity act;
    private final App app;
    private final Markdown md;
    private final float density;
    private final ReactionHandler reactions;
    int maxW, maxH;
    String guildId;
    /** Re-render after a local change (poll vote, revealed spoiler). */
    Runnable onChanged;

    MessageExtras(Activity act, Markdown md, ReactionHandler reactions) {
        this.act = act;
        this.app = App.get(act);
        this.md = md;
        this.reactions = reactions;
        this.density = act.getResources().getDisplayMetrics().density;
        this.components = new Components(act, md);
    }

    private final Components components;

    private int dp(float v) { return (int) (v * density); }

    /** An AutoMod alert (message type 24): what was caught, by which rule, and in which channel. */
    private View autoMod(Message m, Embed e) {
        float d = act.getResources().getDisplayMetrics().density;
        com.fivecord.util.Palette p = com.fivecord.util.Palette.get();
        String rule = null, channel = null, keyword = null, outcome = null;
        for (Embed.Field f : e.fields) {
            if ("rule_name".equals(f.name)) rule = f.value;
            else if ("channel_id".equals(f.name)) channel = f.value;
            else if ("keyword".equals(f.name)) keyword = f.value;
            else if ("decision_outcome".equals(f.name)) outcome = f.value;
        }
        android.widget.LinearLayout box = new android.widget.LinearLayout(act);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setTag("automod_card");
        android.graphics.drawable.GradientDrawable bg = com.fivecord.util.Palette.round(com.fivecord.util.Palette.alpha(p.danger, 0x22), 6 * d);
        bg.setStroke((int) d, com.fivecord.util.Palette.alpha(p.danger, 0x88));
        box.setBackground(bg);
        box.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (10 * d));
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (4 * d);
        box.setLayoutParams(lp);
        TextView head = new TextView(act);
        head.setTextColor(p.textMuted);
        head.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
        com.fivecord.model.Channel ch = channel != null ? App.get(act).store.channel(channel) : null;
        head.setText(("flagged".equals(outcome) ? "AutoMod flagged a message" : "AutoMod blocked a message")
                + (ch != null ? " in #" + ch.name : ""));
        com.fivecord.util.Icons.left(head, R.drawable.mi_security, p.danger, 16);
        head.setCompoundDrawablePadding((int) (6 * d));
        box.addView(head);
        if (e.description != null && !e.description.isEmpty()) {
            TextView body = new TextView(act);
            body.setTag("automod_text");
            body.setText(e.description);
            body.setTextColor(p.text);
            body.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
            body.setPadding(0, (int) (4 * d), 0, (int) (4 * d));
            box.addView(body);
        }
        TextView foot = new TextView(act);
        foot.setTextColor(p.textMuted);
        foot.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
        foot.setText((rule != null ? "Rule: " + rule : "") + (keyword != null && !keyword.isEmpty() ? (rule != null ? " · " : "") + "Keyword: " + keyword : ""));
        if (foot.length() > 0) box.addView(foot);
        return box;
    }

    void bind(Message m, LinearLayout atts, FlowLayout reactRow) {
        atts.removeAllViews();
        boolean loadImages = Net.autoLoadImages(act);
        for (Attachment a : m.attachments) atts.addView(attachment(a, loadImages, maxW, maxH));
        for (Embed e : m.embeds) {
            if ("auto_moderation_message".equals(e.type)) { atts.addView(autoMod(m, e)); continue; }
            atts.addView(embed(e, loadImages));
        }
        for (Sticker s : m.stickers) atts.addView(sticker(s));
        if (m.poll != null) atts.addView(Polls.card(act, m, onChanged));
        components.guildId = guildId;
        components.render(m, atts, maxW);
        if (m.content != null && m.content.length() > 8) {
            java.util.regex.Matcher im = Actions.INVITE.matcher(m.content);
            int shown = 0;
            while (im.find() && shown < 3) { atts.addView(InviteCard.make(act, im.group(1))); shown++; }
        }
        if (m.threadId != null && act instanceof ChatActivity) atts.addView(threadChip(m));
        atts.setVisibility(atts.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        bindReactions(m, reactRow);
    }

    /** "Thread: name ›" chip (with Material icons) under a message that started a thread. */
    private View threadChip(final Message m) {
        TextView t = new TextView(act);
        t.setText("Thread: " + (m.threadName != null ? m.threadName : "open"));
        t.setTextColor(com.fivecord.util.Palette.get().link);
        t.setCompoundDrawables(Icons.get(act, R.drawable.mi_chat_bubble_outline, com.fivecord.util.Palette.get().link, 18), null,
                Icons.get(act, R.drawable.mi_chevron_right, com.fivecord.util.Palette.get().textMuted, 18), null);
        t.setCompoundDrawablePadding(dp(6));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setBackground(com.fivecord.util.Palette.drawable(R.drawable.embed_bg));
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        t.setLayoutParams(lp);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ((ChatActivity) act).openThread(m.threadId, m.threadName); }
        });
        return t;
    }

    // ---- attachments -------------------------------------------------------------

    View attachment(final Attachment a, boolean loadImages, int maxW, int maxH) {
        boolean imagesOn = app.prefs.compactImages();
        if (a.isImage() && imagesOn) {
            int w = a.width, h = a.height;
            if (w <= 0 || h <= 0) { w = maxW; h = maxW * 3 / 5; }
            float s = Math.min(1f, Math.min(maxW / (float) w, maxH / (float) h));
            if (w * s < 48 * density) s = Math.min(48 * density / w, maxH / (float) h);
            final int dw = Math.max(1, (int) (w * s)), dh = Math.max(1, (int) (h * s));
            boolean animate = Net.animate(act);
            final boolean gif = a.isGifv() || a.isGif();
            View out;
            final ImageView iv;
            if (a.isGifv() && a.videoUrl != null && animate && loadImages) {
                // Tenor / GIPHY: a muted looping video, the still shows until it plays
                VideoLoop vl = new VideoLoop(act);
                vl.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_darker));
                iv = vl.still;
                app.images.load(iv, a.sized(dw, dh), dw, dh, false);
                vl.setVideo(a.videoUrl);
                out = vl;
            } else {
                iv = new ImageView(act);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_darker));
                out = iv;
                if (!loadImages) {
                    // data saver: a tap loads the picture
                    iv.setScaleType(ImageView.ScaleType.CENTER);
                    iv.setImageDrawable(Icons.get(act, R.drawable.mi_photo, com.fivecord.util.Palette.get().textMuted, 36));
                    iv.setContentDescription("Tap to load " + (gif ? "GIF" : "image"));
                    out.setLayoutParams(sizedLp(dw, dh));
                    out.setTag(a);
                    out.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            ViewGroup parent = (ViewGroup) v.getParent();
                            if (parent == null) return;
                            int i = parent.indexOfChild(v);
                            parent.removeViewAt(i);
                            parent.addView(attachment(a, true, maxWFor(v), maxHFor()), i);
                        }
                    });
                    return out;
                }
                if (a.isGif() && animate) {
                    final String still = a.sized(dw, dh);
                    app.anim.load(iv, still, new AnimLoader.Fallback() {
                        @Override public void run() { app.images.load(iv, still, dw, dh, false); }
                    });
                } else {
                    app.images.load(iv, a.sized(dw, dh), dw, dh, false);
                }
            }
            iv.setContentDescription(a.description != null ? a.description : a.filename);
            if (gif && !animate) out = withBadge(out, dw, dh);
            if (a.description != null) out = withAlt(out, a, dw, dh);
            if (a.isSpoiler() && !revealed.contains(a.id)) out = spoilerCover(out, a, dw, dh);
            out.setLayoutParams(sizedLp(dw, dh));
            out.setTag(a);
            out.setOnClickListener(attachmentClick);
            return out;
        }
        View other = otherAttachment(a, loadImages, maxW, maxH);
        return a.isSpoiler() && !revealed.contains(a.id) ? spoilerOver(other, a) : other;
    }

    /** Sound, video and plain files. */
    private View otherAttachment(final Attachment a, boolean loadImages, int maxW, int maxH) {
        if (a.url != null && AudioPlayer.isAudio(a)) return AudioPlayer.view(act, a, maxW);
        if (a.url != null && isVideo(a) && loadImages) return videoThumb(a, maxW, maxH);
        TextView tv = new TextView(act);
        boolean video = a.contentType != null && a.contentType.startsWith("video/");
        int icon = a.isGifv() ? R.drawable.mi_gif : a.isImage() ? R.drawable.mi_photo : video ? R.drawable.mi_movie : R.drawable.mi_insert_drive_file;
        tv.setText(a.filename + (a.size > 0 ? "  (" + size(a.size) + ")" : ""));
        tv.setTextColor(com.fivecord.util.Palette.get().link);
        Icons.left(tv, icon, com.fivecord.util.Palette.get().textMuted, 22);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setMinHeight(dp(44));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setTag(a);
        tv.setOnClickListener(attachmentClick);
        return tv;
    }

    /** Spoiler attachments the user has tapped open (for this app session). */
    static final java.util.Set<String> revealed = new java.util.HashSet<>();

    /** Black cover with "SPOILER" over a spoiler picture; a tap reveals it. */
    private View spoilerCover(View content, final Attachment a, int dw, int dh) {
        final FrameLayout f = new FrameLayout(act);
        f.addView(content, new FrameLayout.LayoutParams(dw, dh));
        final TextView cover = new TextView(act);
        cover.setText("SPOILER");
        cover.setGravity(Gravity.CENTER);
        cover.setTextColor(Color.WHITE);
        cover.setTypeface(Typeface.DEFAULT_BOLD);
        cover.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cover.setBackgroundColor(0xFF1E1F22);
        cover.setTag("spoiler");
        cover.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                revealed.add(a.id);
                cover.setVisibility(View.GONE);
            }
        });
        f.addView(cover, new FrameLayout.LayoutParams(dw, dh));
        return f;
    }

    /**
     * Spoiler for a video, sound or file: over a video thumbnail (fixed size) the cover lies on
     * top; a sound or file row is replaced by a cover row until it's tapped.
     */
    private View spoilerOver(final View content, final Attachment a) {
        boolean video = isVideo(a), audio = AudioPlayer.isAudio(a);
        final TextView cover = new TextView(act);
        cover.setText(video ? "SPOILER · video" : audio ? "SPOILER · sound" : "SPOILER · file");
        cover.setGravity(Gravity.CENTER);
        cover.setTextColor(Color.WHITE);
        cover.setTypeface(Typeface.DEFAULT_BOLD);
        cover.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        cover.setBackgroundColor(0xFF1E1F22);
        cover.setTag("spoiler");
        cover.setContentDescription("Spoiler, tap to show");
        ViewGroup.LayoutParams clp = content.getLayoutParams();
        if (clp != null && clp.width > 0 && clp.height > 0) {
            FrameLayout f = new FrameLayout(act);
            f.setLayoutParams(clp);
            f.addView(content, new FrameLayout.LayoutParams(clp.width, clp.height));
            f.addView(cover, new FrameLayout.LayoutParams(clp.width, clp.height));
            cover.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    revealed.add(a.id);
                    cover.setVisibility(View.GONE);
                }
            });
            return f;
        }
        cover.setMinHeight(dp(44));
        cover.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        cover.setLayoutParams(lp);
        cover.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                revealed.add(a.id);
                ViewGroup parent = (ViewGroup) v.getParent();
                if (parent == null) return;
                int i = parent.indexOfChild(v);
                parent.removeViewAt(i);
                if (content.getLayoutParams() == null) content.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                parent.addView(content, i);
            }
        });
        return cover;
    }

    /** "ALT" in the corner of a picture with alt text; a tap on it shows the text. */
    private View withAlt(View content, final Attachment a, int dw, int dh) {
        FrameLayout f = new FrameLayout(act);
        f.addView(content, new FrameLayout.LayoutParams(dw, dh));
        TextView badge = new TextView(act);
        badge.setText("ALT");
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setBackgroundResource(R.drawable.badge_dark);
        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
        badge.setTag("alt_badge");
        badge.setContentDescription("Alt text: " + a.description);
        badge.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ChatActivity.lastAlt = new com.fivecord.ui.kit.M3Dialog.Builder(act).setTitle("Alt text").setMessage(a.description)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton("Copy", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int w) {
                                android.content.ClipboardManager cm = (android.content.ClipboardManager) act.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                                cm.setPrimaryClip(android.content.ClipData.newPlainText("Alt text", a.description));
                            }
                        }).show();
            }
        });
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.RIGHT);
        blp.setMargins(dp(4), dp(4), dp(4), dp(4));
        f.addView(badge, blp);
        return f;
    }

    private int maxWFor(View v) { return maxW; }
    private int maxHFor() { return maxH; }

    private LinearLayout.LayoutParams sizedLp(int dw, int dh) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dw, dh);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(2);
        return lp;
    }

    /** "GIF ▶" badge over a still picture (when GIFs don't play by themselves). */
    private View withBadge(View iv, int dw, int dh) {
        FrameLayout f = new FrameLayout(act);
        f.addView(iv, new FrameLayout.LayoutParams(dw, dh));
        TextView badge = new TextView(act);
        badge.setText("GIF");
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setCompoundDrawables(Icons.get(act, R.drawable.mi_play_arrow, Color.WHITE, 14), null, null, null);
        badge.setCompoundDrawablePadding(dp(2));
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setBackgroundResource(R.drawable.badge_dark);
        badge.setPadding(dp(6), dp(2), dp(6), dp(2));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT);
        blp.setMargins(dp(4), dp(4), dp(4), dp(4));
        f.addView(badge, blp);
        return f;
    }

    private final View.OnClickListener attachmentClick = new View.OnClickListener() {
        @Override public void onClick(View v) {
            Attachment a = (Attachment) v.getTag();
            if (a.contentType != null && a.contentType.startsWith("application/x-5cord")) return; // upload placeholder
            if (a.isGifv() && a.videoUrl != null) {
                MediaActivity.openVideo(act, a.videoUrl, a.linkUrl);
            } else if (a.isGif() && a.url != null) {
                MediaActivity.openGif(act, a.url, a.url);
            } else if (a.isImage() && (a.width > 0 || "image/embed".equals(a.contentType))) {
                int maxDim = Math.max(act.getResources().getDisplayMetrics().widthPixels, act.getResources().getDisplayMetrics().heightPixels);
                ImageActivity.open(act, a.sized(maxDim, maxDim), a.url, a.filename);
            } else if (a.url != null && isVideo(a)) {
                MediaActivity.playVideo(act, a.url, a.filename);
            } else if (a.url != null) {
                LinkTouch.open(act, a.url);
            }
        }
    };

    static boolean isVideo(Attachment a) {
        if (a.contentType != null) return a.contentType.startsWith("video/");
        String f = a.filename == null ? "" : a.filename.toLowerCase(java.util.Locale.ROOT);
        return f.endsWith(".mp4") || f.endsWith(".webm") || f.endsWith(".mov") || f.endsWith(".3gp");
    }

    /** A video: its first frame (Discord's media proxy makes one) with a play button and the length. */
    private View videoThumb(Attachment a, int maxW, int maxH) {
        int w = a.width > 0 ? a.width : 16, h = a.height > 0 ? a.height : 9;
        float s = Math.min(maxW / (float) w, maxH / (float) h);
        int dw = Math.max(dp(120), (int) (w * s)), dh = Math.max(dp(80), (int) (h * s));
        FrameLayout f = new FrameLayout(act);
        ImageView iv = new ImageView(act);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(0xFF000000);
        f.addView(iv, new FrameLayout.LayoutParams(dw, dh));
        String base = a.proxyUrl != null ? a.proxyUrl : a.url;
        if (base.contains("discordapp")) {
            String still = base + (base.contains("?") ? "&" : "?") + "format=jpeg&width=" + dw + "&height=" + dh;
            app.images.load(iv, still, dw, dh, false);
        }
        ImageView play = new ImageView(act);
        play.setScaleType(ImageView.ScaleType.CENTER);
        play.setImageDrawable(Icons.get(act, R.drawable.mi_play_arrow, Color.WHITE, 34));
        android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circle.setColor(0xB3000000);
        play.setBackground(circle);
        f.addView(play, new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER));
        if (a.isClip()) {
            TextView clip = new TextView(act);
            clip.setText(a.title != null ? "CLIP · " + a.title : "CLIP");
            clip.setTextColor(Color.WHITE);
            clip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            clip.setTypeface(Typeface.DEFAULT_BOLD);
            clip.setSingleLine(true);
            clip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            clip.setMaxWidth(dw - dp(8));
            clip.setBackgroundResource(R.drawable.badge_dark);
            clip.setPadding(dp(6), dp(2), dp(6), dp(2));
            clip.setTag("clip_badge");
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT);
            clp.setMargins(dp(4), dp(4), dp(4), dp(4));
            f.addView(clip, clp);
        }
        TextView info = new TextView(act);
        info.setText((a.size > 0 ? size(a.size) : "Video") + (a.isClip() && !a.clipPeople.isEmpty() ? " · with " + android.text.TextUtils.join(", ", a.clipPeople) : ""));
        info.setTextColor(Color.WHITE);
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        info.setBackgroundResource(R.drawable.badge_dark);
        info.setPadding(dp(6), dp(2), dp(6), dp(2));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT);
        ilp.setMargins(dp(4), dp(4), dp(4), dp(4));
        f.addView(info, ilp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dw, dh);
        lp.topMargin = dp(4);
        f.setLayoutParams(lp);
        f.setTag(a);
        f.setContentDescription((a.isClip() ? "Play clip " : "Play video ") + (a.isClip() && a.title != null ? a.title : a.filename));
        f.setOnClickListener(attachmentClick);
        return f;
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return (b / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", b / (1024f * 1024f));
    }

    // ---- embeds ----------------------------------------------------------------------

    private View embed(final Embed e, boolean loadImages) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(4);
        blp.bottomMargin = dp(2);
        box.setLayoutParams(blp);

        View bar = new View(act);
        bar.setBackgroundColor(e.color != 0 ? 0xFF000000 | e.color : com.fivecord.util.Palette.get().bgDarker);
        box.addView(bar, new LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT));

        int innerMax = maxW - dp(4) - dp(20);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(com.fivecord.util.Palette.drawable(R.drawable.embed_bg));
        col.setPadding(dp(10), dp(8), dp(10), dp(8));
        box.addView(col, new LinearLayout.LayoutParams(Math.min(maxW - dp(4), dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT));

        boolean bigThumb = e.thumbnail != null && e.image == null && (e.video || ("link".equals(e.type) && e.description == null) || "article".equals(e.type) && e.description == null);
        boolean sideThumb = e.thumbnail != null && e.image == null && !bigThumb && loadImages;

        // text column (+ small thumbnail on the right)
        LinearLayout textCol = new LinearLayout(act);
        textCol.setOrientation(LinearLayout.VERTICAL);
        if (sideThumb) {
            LinearLayout row = new LinearLayout(act);
            row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            ImageView th = new ImageView(act);
            th.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(72), dp(72));
            tlp.leftMargin = dp(8);
            row.addView(th, tlp);
            app.images.load(th, e.thumbnail.sized(dp(72), dp(72)), dp(72), dp(72), false);
            th.setTag(e.thumbnail);
            th.setOnClickListener(attachmentClick);
            col.addView(row);
        } else {
            col.addView(textCol);
        }

        if (e.providerName != null) textCol.addView(small(e.providerName, com.fivecord.util.Palette.get().subtle, false));
        if (e.authorName != null) {
            LinearLayout ar = new LinearLayout(act);
            ar.setGravity(Gravity.CENTER_VERTICAL);
            if (e.authorIcon != null && loadImages) {
                ImageView ai = new ImageView(act);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(20), dp(20));
                alp.rightMargin = dp(6);
                ar.addView(ai, alp);
                app.images.load(ai, e.authorIcon, dp(20), dp(20), true);
            }
            TextView an = small(e.authorName, com.fivecord.util.Palette.get().textBright, true);
            if (e.authorUrl != null) linkify(an, e.authorUrl);
            ar.addView(an);
            textCol.addView(ar);
        }
        if (e.title != null) {
            TextView t = new TextView(act);
            t.setText(md.render(e.title, guildId));
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            t.setTextColor(e.url != null ? com.fivecord.util.Palette.get().link : com.fivecord.util.Palette.get().textBright);
            if (e.url != null) linkify(t, e.url);
            t.setPadding(0, dp(2), 0, dp(2));
            textCol.addView(t);
        }
        if (e.description != null) {
            TextView d = text(md.render(e.description, guildId), 14);
            if (!"rich".equals(e.type)) { d.setMaxLines(4); d.setEllipsize(TextUtils.TruncateAt.END); }
            textCol.addView(d);
        }
        // fields: inline ones share a row, two at a time (phones are narrow)
        LinearLayout pair = null;
        for (Embed.Field f : e.fields) {
            LinearLayout fv = new LinearLayout(act);
            fv.setOrientation(LinearLayout.VERTICAL);
            fv.setPadding(0, dp(4), dp(6), 0);
            fv.addView(small(f.name, com.fivecord.util.Palette.get().textBright, true));
            fv.addView(text(md.render(f.value, guildId), 14));
            if (f.inline) {
                if (pair == null || pair.getChildCount() >= 2) {
                    pair = new LinearLayout(act);
                    textCol.addView(pair);
                }
                pair.addView(fv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            } else {
                pair = null;
                textCol.addView(fv);
            }
        }
        if (pair != null && pair.getChildCount() == 1) pair.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1));

        Attachment big = e.image != null ? e.image : bigThumb ? e.thumbnail : null;
        if (big != null && loadImages) {
            View iv = attachment(big, true, innerMax, maxH);
            if (e.video && e.url != null) {
                // video link (YouTube…): picture with a play mark, opens the page
                FrameLayout f = new FrameLayout(act);
                ViewGroup.LayoutParams ilp = iv.getLayoutParams();
                f.setLayoutParams(ilp);
                iv.setLayoutParams(new FrameLayout.LayoutParams(ilp.width, ilp.height));
                f.addView(iv);
                ImageView play = new ImageView(act);
                play.setImageResource(R.drawable.mi_play_arrow);
                play.setPadding(dp(12), dp(12), dp(12), dp(12));
                android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
                circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                circle.setColor(0xB3000000);
                play.setBackground(circle);
                play.setContentDescription("Play video");
                f.addView(play, new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER));
                iv.setOnClickListener(null);
                iv.setClickable(false);
                linkify(f, e.url);
                iv = f;
            }
            col.addView(iv);
        }
        if (e.footerText != null || e.timestamp != null) {
            String ft = e.footerText != null ? e.footerText : "";
            long ts = TimeFmt.parseIso(e.timestamp);
            if (ts > 0) ft += (ft.length() > 0 ? " • " : "") + TimeFmt.message(act, ts);
            TextView f = small(ft, com.fivecord.util.Palette.get().subtle, false);
            f.setPadding(0, dp(6), 0, 0);
            col.addView(f);
        }
        return box;
    }

    private TextView small(CharSequence s, int color, boolean bold) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView text(CharSequence s, int sp) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextColor(com.fivecord.util.Palette.c(R.color.text));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setOnTouchListener(LinkTouch.INSTANCE);
        EmojiSpan.bind(t, app.images);
        return t;
    }

    private void linkify(View v, final String url) {
        v.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { LinkTouch.open(act, url); } });
    }

    // ---- stickers ----------------------------------------------------------------------

    private View sticker(final Sticker s) {
        if (app.prefs.compactImages()) {
            final ImageView iv = new ImageView(act);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(140), dp(140));
            lp.topMargin = dp(4);
            iv.setLayoutParams(lp);
            iv.setContentDescription("Sticker: " + s.name);
            bindSticker(act, iv, s, dp(140));
            return iv;
        }
        TextView t = small("[Sticker: " + s.name + "]", com.fivecord.util.Palette.get().subtle, false);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    /**
     * Show a sticker: Lottie ones (most built-in stickers) through the vector player, APNG
     * and GIF ones animated, otherwise the still PNG.
     */
    static void bindSticker(android.content.Context ctx, final ImageView iv, final Sticker s, final int px) {
        final App app = App.get(ctx);
        if (s.format == Sticker.LOTTIE) {
            app.anim.load(iv, s.animUrl(), null);
            return;
        }
        if (s.format != Sticker.PNG && Net.animate(ctx)) {
            app.anim.load(iv, s.animUrl(), new AnimLoader.Fallback() {
                @Override public void run() { app.images.loadAlpha(iv, s.url(160), px, px); }
            });
            return;
        }
        app.images.loadAlpha(iv, s.url(160), px, px);
    }

    // ---- reactions ----------------------------------------------------------------------

    private void bindReactions(final Message m, FlowLayout row) {
        row.removeAllViews();
        if (m.reactions.isEmpty()) { row.setVisibility(View.GONE); return; }
        row.setVisibility(View.VISIBLE);
        for (final Reaction r : m.reactions) {
            LinearLayout chip = new LinearLayout(act);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            if (r.burst) chip.setBackground(burstBackground(r));
            else chip.setBackground(com.fivecord.util.Palette.drawable(r.me ? R.drawable.react_bg_me : R.drawable.react_bg));
            chip.setPadding(dp(8), 0, dp(8), 0);
            chip.setMinimumHeight(dp(34));
            if (r.emoji.isCustom()) {
                ImageView iv = new ImageView(act);
                chip.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));
                app.images.loadAlpha(iv, r.emoji.url(48), dp(20), dp(20));
            } else {
                TextView e = new TextView(act);
                e.setText(r.emoji.name);
                e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                e.setTextColor(com.fivecord.util.Palette.get().textBright);
                chip.addView(e);
            }
            if (r.burst) {
                ImageView spark = new ImageView(act);
                spark.setImageResource(R.drawable.mi_auto_awesome);
                spark.setColorFilter(burstColor(r));
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(12), dp(12));
                sp.gravity = Gravity.TOP;
                sp.topMargin = dp(5);
                chip.addView(spark, sp);
            }
            TextView c = new TextView(act);
            c.setText(String.valueOf(r.count));
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            c.setTypeface(Typeface.DEFAULT_BOLD);
            c.setTextColor(r.burst ? burstColor(r) : r.me ? com.fivecord.util.Palette.get().reactMeText : com.fivecord.util.Palette.get().reactText);
            c.setPadding(dp(6), 0, 0, 0);
            chip.addView(c);
            chip.setTag(r.burst ? "reaction_burst" : "reaction");
            chip.setContentDescription((r.burst ? "Super reaction " : "") + r.emoji.name + ", " + r.count + (r.me ? ", you reacted" : ""));
            chip.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { reactions.toggle(m, r); } });
            chip.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { reactions.showWho(m, r); return true; } });
            row.addView(chip, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));
        }
        ImageView add = new ImageView(act);
        add.setImageResource(R.drawable.mi_add_reaction);
        add.setColorFilter(com.fivecord.util.Palette.get().subtle);
        add.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        add.setBackground(com.fivecord.util.Palette.drawable(R.drawable.react_bg));
        add.setPadding(dp(10), 0, dp(10), 0);
        add.setContentDescription("Add reaction");
        add.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { reactions.addReaction(m); } });
        row.addView(add, new ViewGroup.LayoutParams(dp(44), dp(34)));
    }

    /** The super reaction's main color: Discord's first burst color, or the accent. */
    static int burstColor(Reaction r) {
        int c = r.colors.length > 0 ? r.colors[0] : com.fivecord.util.Palette.get().accent;
        // keep it readable on dark and light backgrounds
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(c, hsv);
        if (hsv[2] < 0.55f) { hsv[2] = 0.75f; c = android.graphics.Color.HSVToColor(hsv); }
        return c | 0xFF000000;
    }

    /** A glowing chip: a gradient of the burst colors, stronger when it's yours. */
    private android.graphics.drawable.Drawable burstBackground(Reaction r) {
        int a = burstColor(r);
        int b = r.colors.length > 1 ? (r.colors[1] | 0xFF000000) : a;
        int alpha = r.me ? 0x66 : 0x2E;
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[] { (a & 0xFFFFFF) | (alpha << 24), (b & 0xFFFFFF) | (alpha << 24) });
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), r.me ? a : (a & 0xFFFFFF) | 0x99000000);
        android.graphics.drawable.GradientDrawable pressed = new android.graphics.drawable.GradientDrawable();
        pressed.setCornerRadius(dp(8));
        pressed.setColor((a & 0xFFFFFF) | 0x99000000);
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[] { android.R.attr.state_pressed }, pressed);
        s.addState(new int[0], g);
        return s;
    }
}
