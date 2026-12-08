package com.fivecord.util;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.QuoteSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.text.style.UnderlineSpan;

import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.Role;
import com.fivecord.model.User;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Small Discord-flavoured markdown -> Spannable renderer.
 * Supports: code blocks, inline code, **bold**, *italic* / _italic_, __underline__,
 * ~~strike~~, ||spoiler||, > quotes, # headers, [masked](links), bare URLs,
 * user/role/channel mentions, custom emoji and <t:..> timestamps.
 */
public final class Markdown {
    private static final int MAX_DEPTH = 8;

    private static final Pattern LIST = Pattern.compile("( *)([-*]|\\d{1,3}\\.) (?=\\S)");
    private static final Pattern ANGLE = Pattern.compile(
            "<(@!?|@&|#)(\\d{15,21})>|<a?:(\\w{1,32}):(\\d{15,21})>|<t:(-?\\d{1,13})(?::([tTdDfFR]))?>|<(https?://[^\\s>]+)>");
    private static final Pattern MASKED = Pattern.compile("\\[([^\\[\\]\\n]{1,256})\\]\\((https?://[^\\s)]+)\\)");
    private static final Pattern URL = Pattern.compile("https?://[^\\s<]+[^\\s<.,:;\"')\\]!?*_~|]");

    private final Context ctx;
    private final Store store;
    private Message msg;
    private int emojiPx;
    private final float density;
    private static final Pattern CUSTOM_EMOJI = Pattern.compile("<a?:\\w{1,32}:\\d{15,21}>");

    public Markdown(Context ctx, Store store) {
        this.ctx = ctx;
        this.store = store;
        this.density = ctx.getResources().getDisplayMetrics().density;
    }

    /** True when the text is only emoji (custom or unicode, up to 27): Discord shows these large. */
    public static boolean onlyEmoji(String s) {
        if (s == null) return false;
        String rest = CUSTOM_EMOJI.matcher(s).replaceAll("\u0001");
        int count = 0;
        for (int i = 0; i < rest.length(); ) {
            int cp = rest.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isWhitespace(cp)) continue;
            if (cp == 1) { count++; continue; }
            if (cp == 0x200D || (cp >= 0xFE00 && cp <= 0xFE0F) || (cp >= 0x1F3FB && cp <= 0x1F3FF) || cp == 0x20E3
                    || (cp >= 0xE0020 && cp <= 0xE007F)) continue; // joiners, variation selectors, skin tones, keycaps, tags
            if (cp >= 0x1F1E6 && cp <= 0x1F1FF) { count++; continue; } // flags (pairs count double, fine)
            if (cp < 0x2100 || Character.isLetterOrDigit(cp)) return false;
            int type = Character.getType(cp);
            if (type != Character.OTHER_SYMBOL && type != Character.MATH_SYMBOL && type != Character.UNASSIGNED) return false;
            count++;
        }
        return count > 0 && count <= 27;
    }

    public CharSequence render(Message m) {
        msg = m;
        SpannableStringBuilder out = new SpannableStringBuilder();
        String s = m.content == null ? "" : m.content;
        boolean jumbo = onlyEmoji(s);
        emojiPx = (int) ((jumbo ? 44 : 22) * density);
        parse(s, 0, s.length(), out, 0, true);
        if (jumbo) out.setSpan(new RelativeSizeSpan(2f), 0, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        msg = null;
        return out;
    }

    /** Render arbitrary markdown (embed descriptions and fields) with the same rules. */
    public CharSequence render(String s, String guildId) {
        Message m = new Message();
        m.content = s;
        m.guildId = guildId;
        return render(m);
    }

    /** Plain one-line preview (reply bar, notifications). */
    public static String plain(String s) {
        if (s == null) return "";
        s = s.replaceAll("```[a-zA-Z0-9]*\\n?", "").replaceAll("[*_~`|]{1,3}", "");
        s = s.replaceAll("<a?:(\\w+):\\d+>", ":$1:");
        s = s.replace('\n', ' ');
        return s.length() > 140 ? s.substring(0, 140) + "…" : s;
    }

    private void parse(String s, int start, int end, SpannableStringBuilder out, int depth, boolean allowBlocks) {
        int i = start;
        while (i < end) {
            char c = s.charAt(i);
            boolean lineStart = i == 0 || s.charAt(i - 1) == '\n';

            // escapes
            if (c == '\\' && i + 1 < end && "\\*_~`|<>#[]()".indexOf(s.charAt(i + 1)) >= 0) {
                out.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            // code block
            if (allowBlocks && s.startsWith("```", i)) {
                int close = s.indexOf("```", i + 3);
                if (close >= 0 && close + 3 <= end) {
                    String body = s.substring(i + 3, close);
                    int nl = body.indexOf('\n');
                    if (nl >= 0 && nl < 16 && body.substring(0, nl).matches("[A-Za-z0-9+#.-]*")) body = body.substring(nl + 1);
                    if (body.endsWith("\n")) body = body.substring(0, body.length() - 1);
                    if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                    int st = out.length();
                    out.append(body);
                    span(out, st, new TypefaceSpan("monospace"), new BackgroundColorSpan(Palette.get().codeBg));
                    i = close + 3;
                    if (i < end && s.charAt(i) == '\n') { out.append('\n'); i++; }
                    continue;
                }
            }
            // inline code
            if (c == '`') {
                int ticks = s.startsWith("``", i) ? 2 : 1;
                String delim = ticks == 2 ? "``" : "`";
                int close = s.indexOf(delim, i + ticks);
                if (close > i + ticks && close + ticks <= end) {
                    int st = out.length();
                    out.append(s, i + ticks, close);
                    span(out, st, new TypefaceSpan("monospace"), new BackgroundColorSpan(Palette.get().codeBg));
                    i = close + ticks;
                    continue;
                }
            }
            if (allowBlocks && lineStart && depth < MAX_DEPTH) {
                // block quote
                if (s.startsWith("> ", i) || (s.startsWith(">", i) && i + 1 < end && s.charAt(i + 1) == '\n')) {
                    int eol = s.indexOf('\n', i);
                    if (eol < 0 || eol > end) eol = end;
                    int st = out.length();
                    parse(s, Math.min(i + 2, eol), eol, out, depth + 1, false);
                    if (out.length() == st) out.append(' ');
                    out.setSpan(new QuoteSpan(Palette.get().quote), st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = eol;
                    continue;
                }
                // headers
                if (c == '#') {
                    int level = 0;
                    while (i + level < end && s.charAt(i + level) == '#' && level < 4) level++;
                    if (level <= 3 && i + level < end && s.charAt(i + level) == ' ') {
                        int eol = s.indexOf('\n', i);
                        if (eol < 0 || eol > end) eol = end;
                        int st = out.length();
                        parse(s, i + level + 1, eol, out, depth + 1, false);
                        float size = level == 1 ? 1.4f : level == 2 ? 1.25f : 1.1f;
                        span(out, st, new StyleSpan(Typeface.BOLD), new RelativeSizeSpan(size));
                        i = eol;
                        continue;
                    }
                }
                // subtext: "-# small grey line"
                if (s.startsWith("-# ", i)) {
                    int eol = s.indexOf('\n', i);
                    if (eol < 0 || eol > end) eol = end;
                    int st = out.length();
                    parse(s, i + 3, eol, out, depth + 1, false);
                    span(out, st, new RelativeSizeSpan(0.8f), new ForegroundColorSpan(Palette.get().textMuted));
                    i = eol;
                    continue;
                }
                // lists: "- item", "* item", "1. item" (two spaces deeper per level)
                Matcher li = LIST.matcher(s);
                li.region(i, end);
                if (li.lookingAt()) {
                    int indent = li.group(1).length() / 2;
                    String mark = li.group(2);
                    StringBuilder pad = new StringBuilder();
                    for (int k = 0; k < indent; k++) pad.append("    ");
                    out.append(pad).append(mark.matches("\\d+\\.") ? mark + " " : indent > 0 ? "◦ " : "• ");
                    i = li.end();
                    continue;
                }
            }
            if (depth < MAX_DEPTH) {
                int n = inline(s, i, end, out, depth, "**", new StyleSpan(Typeface.BOLD));
                if (n < 0) n = inline(s, i, end, out, depth, "__", new UnderlineSpan());
                if (n < 0) n = inline(s, i, end, out, depth, "~~", new StrikethroughSpan());
                if (n < 0) n = inline(s, i, end, out, depth, "||", new BackgroundColorSpan(Palette.get().spoilerBg));
                if (n < 0 && (c == '*' || c == '_') && italicOpens(s, i, end)) {
                    n = inline(s, i, end, out, depth, String.valueOf(c), new StyleSpan(Typeface.ITALIC));
                }
                if (n >= 0) { i = n; continue; }
            }
            if (c == '<') {
                Matcher m = ANGLE.matcher(s);
                m.region(i, end);
                if (m.lookingAt()) {
                    angle(m, out);
                    i = m.end();
                    continue;
                }
            }
            if (c == '[') {
                Matcher m = MASKED.matcher(s);
                m.region(i, end);
                if (m.lookingAt()) {
                    int st = out.length();
                    out.append(m.group(1));
                    span(out, st, new URLSpan(m.group(2)), new ForegroundColorSpan(Palette.get().link));
                    i = m.end();
                    continue;
                }
            }
            if (c == 'h' && (s.startsWith("http://", i) || s.startsWith("https://", i))) {
                Matcher m = URL.matcher(s);
                m.region(i, end);
                if (m.lookingAt()) {
                    int st = out.length();
                    out.append(m.group());
                    span(out, st, new URLSpan(m.group()), new ForegroundColorSpan(Palette.get().link));
                    i = m.end();
                    continue;
                }
            }
            out.append(c);
            i++;
        }
    }

    private static boolean italicOpens(String s, int i, int end) {
        if (i + 1 >= end || Character.isWhitespace(s.charAt(i + 1))) return false;
        // snake_case words are not italic
        return s.charAt(i) != '_' || i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1));
    }

    /** Try a symmetric delimiter at i. Returns index after the closing delimiter, or -1. */
    private int inline(String s, int i, int end, SpannableStringBuilder out, int depth, String d, Object what) {
        if (!s.startsWith(d, i)) return -1;
        int from = i + d.length();
        int close = from;
        while (true) {
            close = s.indexOf(d, close + (close == from ? 1 : 0));
            if (close < 0 || close + d.length() > end) return -1;
            if (close == from) return -1;
            // single-char italic must not swallow a doubled delimiter
            if (d.length() == 1 && close + 1 < end && s.charAt(close + 1) == d.charAt(0)) { close += 2; continue; }
            if (d.equals("_") && close + 1 < end && Character.isLetterOrDigit(s.charAt(close + 1))) { close += 1; continue; }
            if (d.length() == 1 && Character.isWhitespace(s.charAt(close - 1))) { close += 1; continue; }
            // "***x***": close on the last pair so the inner "*x*" stays italic
            if (d.length() == 2) while (close + 2 < end && s.charAt(close + 2) == d.charAt(0)) close++;
            break;
        }
        int st = out.length();
        parse(s, from, close, out, depth + 1, false);
        out.setSpan(what, st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return close + d.length();
    }

    private void angle(Matcher m, SpannableStringBuilder out) {
        int st = out.length();
        if (m.group(1) != null) {
            String kind = m.group(1), id = m.group(2);
            String label;
            if (kind.startsWith("@") && !kind.equals("@&")) {
                User u = null;
                if (msg != null) for (User x : msg.mentions) if (x.id.equals(id)) u = x;
                if (u == null && store.me != null && store.me.id.equals(id)) u = store.me;
                label = "@" + (u != null ? store.displayName(msg != null ? msg.guildId : null, u, null) : "unknown-user");
            } else if (kind.equals("@&")) {
                Guild g = msg != null ? store.guild(msg.guildId) : null;
                Role r = g != null ? g.roles.get(id) : null;
                label = "@" + (r != null ? r.name : "role");
                if (r != null && r.color != 0) {
                    out.append(label);
                    span(out, st, new ForegroundColorSpan(0xFF000000 | r.color), new BackgroundColorSpan((0x40 << 24) | r.color));
                    return;
                }
            } else {
                Channel c = store.channel(id);
                label = c != null ? c.title() : "#unknown-channel";
            }
            out.append(label);
            span(out, st, new ForegroundColorSpan(Palette.get().mentionFg), new BackgroundColorSpan(Palette.get().mentionBg));
        } else if (m.group(3) != null) {
            boolean big = emojiPx > 30 * density;
            com.fivecord.model.Emoji e = com.fivecord.model.Emoji.custom(m.group(4), m.group(3), m.group(0).startsWith("<a:"));
            out.append(':').append(m.group(3)).append(':');
            span(out, st, new EmojiSpan(e.url(big ? 128 : 64), m.group(3), emojiPx));
        } else if (m.group(5) != null) {
            long secs;
            try { secs = Long.parseLong(m.group(5)); } catch (NumberFormatException e) { secs = 0; }
            char style = m.group(6) != null ? m.group(6).charAt(0) : 'f';
            out.append(TimeFmt.stamp(ctx, secs * 1000, style));
            span(out, st, new BackgroundColorSpan(Palette.get().selected));
        } else if (m.group(7) != null) {
            out.append(m.group(7));
            span(out, st, new URLSpan(m.group(7)), new ForegroundColorSpan(Palette.get().link));
        }
    }

    private static void span(SpannableStringBuilder out, int st, Object... spans) {
        for (Object o : spans) out.setSpan(o, st, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
