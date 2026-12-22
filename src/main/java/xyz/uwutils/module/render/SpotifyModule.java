package xyz.uwutils.module.render;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import xyz.uwutils.gui.moon.MoonFonts;
import xyz.uwutils.gui.moon.MoonRender;
import xyz.uwutils.gui.moon.MoonScreen;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.util.RenderUtils;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Spotify HUD: reads the Windows system media session through a persistent
 * PowerShell SMTC bridge, fetches time-synced lyrics from LRCLIB and renders
 * the current three lines with the active line highlighted.
 */
public class SpotifyModule extends Module {

    public static SpotifyModule instance;
    public static ButtonSetting showLyrics, showProgress;
    public static SliderSetting lines, scale, xPos, yPos;

    private static final long RETRY_EMPTY_MS = 30000L;
    private static final int MAX_LYRIC_BYTES = 512 * 1024;
    private static final int MAX_LINES = 512;
    private static final float PANEL_W = 250.0f;
    private static final float PAD = 8.0f;

    private static final Pattern TIME_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern WORD_TAG = Pattern.compile("<\\d{1,3}:\\d{1,2}(?:\\.\\d{1,3})?>");

    private static final class State {
        volatile boolean active;
        volatile boolean playing;
        volatile String title = "";
        volatile String artist = "";
        volatile String album = "";
        volatile long positionMs;
        volatile long durationMs;
        volatile long updatedAt;
    }

    private static final class LyricLine {
        final long timeMs;
        final String text;

        LyricLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    private static final class Lyrics {
        final List<LyricLine> lines;
        final long fetchedAt;

        Lyrics(List<LyricLine> lines) {
            this.lines = lines;
            this.fetchedAt = System.currentTimeMillis();
        }
    }

    private static final State STATE = new State();
    private static final Map<String, Lyrics> CACHE = new ConcurrentHashMap<String, Lyrics>();
    private static final Set<String> PENDING = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final Object PROCESS_LOCK = new Object();
    private static volatile boolean running;
    private static volatile Process process;
    private static volatile String trackKey = "";
    private static volatile Lyrics currentLyrics;
    private static ExecutorService lyricExecutor;

    public SpotifyModule(int key) {
        super("Spotify", Category.render, key);
        instance = this;
    }

    public void link() {
        showLyrics = (ButtonSetting) ModuleManager.setting(this, "Show lyrics");
        showProgress = (ButtonSetting) ModuleManager.setting(this, "Show progress");
        lines = (SliderSetting) ModuleManager.setting(this, "Lines");
        scale = (SliderSetting) ModuleManager.setting(this, "Scale");
        xPos = (SliderSetting) ModuleManager.setting(this, "X");
        yPos = (SliderSetting) ModuleManager.setting(this, "Y");
    }

    @Override
    public void onEnable() {
        if (running) {
            return;
        }
        running = true;
        lyricExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "UwUtils-Spotify-Lyrics");
            t.setDaemon(true);
            return t;
        });
        Thread worker = new Thread(SpotifyModule::bridgeLoop, "UwUtils-Spotify-Bridge");
        worker.setDaemon(true);
        worker.start();
    }

    @Override
    public void onDisable() {
        running = false;
        Process p = process;
        process = null;
        if (p != null) {
            try {
                p.destroy();
            } catch (Throwable ignored) {
            }
        }
        ExecutorService ex = lyricExecutor;
        lyricExecutor = null;
        if (ex != null) {
            ex.shutdownNow();
        }
        PENDING.clear();
        STATE.active = false;
        STATE.playing = false;
        trackKey = "";
        currentLyrics = null;
    }

    /* --------------------------------------------------------------- bridge */

    private static void bridgeLoop() {
        File script = extractBridge();
        if (script == null) {
            return;
        }
        while (running) {
            Process p = null;
            try {
                ProcessBuilder pb = new ProcessBuilder(
                        "powershell.exe", "-NoProfile", "-NonInteractive",
                        "-ExecutionPolicy", "Bypass", "-File", script.getAbsolutePath());
                pb.redirectErrorStream(true);
                p = pb.start();
                process = p;
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while (running && (line = reader.readLine()) != null) {
                    if (line.isEmpty()) {
                        continue;
                    }
                    try {
                        applyLine(line);
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (p != null) {
                    try {
                        p.destroy();
                    } catch (Throwable ignored) {
                    }
                }
                if (process == p) {
                    process = null;
                }
            }
            if (running) {
                try {
                    Thread.sleep(1500L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private static File extractBridge() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.mcDataDir == null) {
            return null;
        }
        try {
            InputStream in = SpotifyModule.class.getResourceAsStream("/assets/uwutils/smtc-bridge.ps1");
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            byte[] data = out.toByteArray();

            File dir = new File(mc.mcDataDir, "config/uwutils");
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            File target = new File(dir, "smtc-bridge.ps1");
            if (target.exists() && target.length() == (long) data.length) {
                return target;
            }
            FileOutputStream fos = new FileOutputStream(target);
            try {
                fos.write(data);
            } finally {
                fos.close();
            }
            return target;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void applyLine(String line) {
        JsonObject o = new JsonParser().parse(line).getAsJsonObject();
        boolean active = optBool(o, "active", false);
        if (!active) {
            STATE.active = false;
            STATE.playing = false;
            return;
        }
        String title = optString(o, "title");
        String artist = optString(o, "artist");
        String album = optString(o, "album");
        boolean playing = optBool(o, "playing", false);
        long positionMs = optLong(o, "positionMs", 0L);
        long durationMs = optLong(o, "durationMs", 0L);
        long updatedAt = optLong(o, "updatedAt", 0L);

        String newKey = (title + "\u0001" + artist).toLowerCase();
        if (!newKey.equals(trackKey)) {
            trackKey = newKey;
            currentLyrics = CACHE.get(newKey);
            requestLyrics(newKey, title, artist, album, durationMs);
        } else if (currentLyrics == null) {
            requestLyrics(newKey, title, artist, album, durationMs);
        }

        STATE.title = title;
        STATE.artist = artist;
        STATE.album = album;
        STATE.playing = playing;
        STATE.positionMs = positionMs;
        STATE.durationMs = durationMs;
        STATE.updatedAt = updatedAt;
        STATE.active = true;
    }

    /* --------------------------------------------------------------- lyrics */

    private static void requestLyrics(String key, String title, String artist, String album, long durationMs) {
        if (key.isEmpty() || title.isEmpty()) {
            return;
        }
        Lyrics cached = key.equals(trackKey) ? currentLyrics : CACHE.get(key);
        if (cached != null) {
            if (!cached.lines.isEmpty() || System.currentTimeMillis() - cached.fetchedAt < RETRY_EMPTY_MS) {
                if (key.equals(trackKey)) {
                    currentLyrics = cached;
                }
                return;
            }
        }
        ExecutorService ex = lyricExecutor;
        if (ex == null || !running || !PENDING.add(key)) {
            return;
        }
        final String fArtist = artist;
        final String fAlbum = album;
        final long fDuration = durationMs;
        try {
            ex.submit(() -> {
                try {
                    List<LyricLine> parsed = fetchLyrics(title, fArtist, fAlbum, fDuration);
                    Lyrics lyrics = new Lyrics(parsed);
                    CACHE.put(key, lyrics);
                    if (key.equals(trackKey)) {
                        currentLyrics = lyrics;
                    }
                } catch (Throwable ignored) {
                    CACHE.put(key, new Lyrics(new ArrayList<LyricLine>()));
                } finally {
                    PENDING.remove(key);
                }
            });
        } catch (Throwable t) {
            PENDING.remove(key);
        }
    }

    private static List<LyricLine> fetchLyrics(String title, String artist, String album, long durationMs) {
        String synced = null;
        try {
            StringBuilder url = new StringBuilder("https://lrclib.net/api/get?artist_name=");
            url.append(enc(artist)).append("&track_name=").append(enc(title));
            if (!album.isEmpty()) {
                url.append("&album_name=").append(enc(album));
            }
            int secs = (int) Math.max(0L, durationMs / 1000L);
            if (secs > 0) {
                url.append("&duration=").append(secs);
            }
            JsonElement root = httpJson(url.toString());
            if (root != null && root.isJsonObject()) {
                synced = optSynced(root.getAsJsonObject());
            }
        } catch (Throwable ignored) {
        }
        if (synced == null) {
            try {
                String q = artist.isEmpty() ? title : title + " " + artist;
                JsonElement root = httpJson("https://lrclib.net/api/search?q=" + enc(q));
                if (root != null && root.isJsonArray()) {
                    JsonArray arr = root.getAsJsonArray();
                    int limit = Math.min(arr.size(), 5);
                    for (int i = 0; i < limit; i++) {
                        JsonElement el = arr.get(i);
                        if (!el.isJsonObject()) {
                            continue;
                        }
                        synced = optSynced(el.getAsJsonObject());
                        if (synced != null) {
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (synced == null || synced.isEmpty()) {
            return new ArrayList<LyricLine>();
        }
        return parseLrc(synced);
    }

    private static String optSynced(JsonObject o) {
        if (o == null || !o.has("syncedLyrics") || o.get("syncedLyrics").isJsonNull()) {
            return null;
        }
        String s = o.get("syncedLyrics").getAsString();
        return s == null || s.trim().isEmpty() ? null : s;
    }

    private static JsonElement httpJson(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", "UwUtils/1.0.0 (+https://github.com/fonfon08/UwUtils)");
        conn.setRequestProperty("Accept", "application/json");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                return null;
            }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_LYRIC_BYTES) {
                    break;
                }
                out.write(buf, 0, n);
            }
            in.close();
            return new JsonParser().parse(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } finally {
            conn.disconnect();
        }
    }

    static List<LyricLine> parseLrc(String lrc) {
        List<LyricLine> out = new ArrayList<LyricLine>();
        String[] rows = lrc.split("\r?\n");
        for (String row : rows) {
            if (row == null || row.isEmpty()) {
                continue;
            }
            Matcher m = TIME_TAG.matcher(row);
            List<Long> stamps = new ArrayList<Long>();
            int end = 0;
            while (m.find()) {
                int min = Integer.parseInt(m.group(1));
                int sec = Integer.parseInt(m.group(2));
                String frac = m.group(3);
                long ms = 0L;
                if (frac != null) {
                    if (frac.length() == 1) {
                        ms = Long.parseLong(frac) * 100L;
                    } else if (frac.length() == 2) {
                        ms = Long.parseLong(frac) * 10L;
                    } else {
                        ms = Long.parseLong(frac.substring(0, 3));
                    }
                }
                stamps.add((long) min * 60000L + (long) sec * 1000L + ms);
                end = m.end();
            }
            if (stamps.isEmpty() || end >= row.length()) {
                continue;
            }
            String text = row.substring(end);
            text = WORD_TAG.matcher(text).replaceAll("").trim();
            if (text.isEmpty()) {
                continue;
            }
            for (Long t : stamps) {
                out.add(new LyricLine(t, text));
            }
        }
        Collections.sort(out, new Comparator<LyricLine>() {
            @Override
            public int compare(LyricLine a, LyricLine b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        if (out.size() > MAX_LINES) {
            out = new ArrayList<LyricLine>(out.subList(0, MAX_LINES));
        }
        return out;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static boolean optBool(JsonObject o, String key, boolean def) {
        try {
            return o.has(key) && !o.get(key).isJsonNull() && o.get(key).getAsBoolean();
        } catch (Throwable t) {
            return def;
        }
    }

    private static String optString(JsonObject o, String key) {
        try {
            return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static long optLong(JsonObject o, String key, long def) {
        try {
            return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsLong() : def;
        } catch (Throwable t) {
            return def;
        }
    }

    /* --------------------------------------------------------------- render */

    private static long currentPositionMs() {
        long pos = STATE.positionMs;
        if (STATE.playing && STATE.updatedAt > 0L) {
            long delta = System.currentTimeMillis() - STATE.updatedAt;
            if (delta > 0L && delta < 6L * 3600L * 1000L) {
                pos += delta;
            }
        }
        if (STATE.durationMs > 0L) {
            pos = Math.min(pos, STATE.durationMs);
        }
        return Math.max(0L, pos);
    }

    private static int currentLineIndex(List<LyricLine> lines, long pos) {
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).timeMs <= pos + 60L) {
                idx = i;
            } else {
                break;
            }
        }
        return idx;
    }

    public static void renderHud() {
        if (!STATE.active || mc.thePlayer == null || mc.theWorld == null) {
            return;
        }
        String title = STATE.title;
        if (title == null || title.isEmpty()) {
            return;
        }
        float sc = Math.max(0.25f, Math.min(4.0f, (float) scale.getInput()));
        float px = (float) xPos.getInput();
        float py = (float) yPos.getInput();
        int accent = MoonScreen.accent() | 0xFF000000;
        int white = 0xFFFFFFFF;
        int dim = 0xFFAAAAAA;
        int faint = 0xFF6E6E6E;

        boolean lyricsOn = showLyrics.isToggled();
        boolean progressOn = showProgress.isToggled();
        int visible = Math.max(1, Math.min(7, (int) lines.getInput()));

        long pos = currentPositionMs();
        long dur = Math.max(0L, STATE.durationMs);
        String artist = STATE.artist == null ? "" : STATE.artist;
        Lyrics lyrics = currentLyrics;
        int curIdx = -1;
        List<LyricLine> lrc = null;
        if (lyrics != null && !lyrics.lines.isEmpty()) {
            lrc = lyrics.lines;
            curIdx = currentLineIndex(lrc, pos);
        }

        float titleH = MoonFonts.BODY.getHeight("Ag");
        float lineH = MoonFonts.SMALL.getHeight("Ag") + 3.0f;
        float headerH = titleH + 2.0f + lineH;
        float progressBlock = progressOn ? 14.0f : 0.0f;
        float lyricBlock = 0.0f;
        int first = 0, last = -1;
        if (lyricsOn) {
            lyricBlock = 8.0f;
            if (lrc != null && curIdx >= 0) {
                int half = (visible - 1) / 2;
                first = Math.max(0, curIdx - half);
                last = Math.min(lrc.size() - 1, first + visible - 1);
                if (last - first + 1 < visible) {
                    first = Math.max(0, last - visible + 1);
                }
                lyricBlock += (float) (last - first + 1) * (lineH + 1.0f);
            } else {
                lyricBlock += lineH + 1.0f;
            }
        }
        float panelH = PAD + headerH + progressBlock + lyricBlock + PAD;

        GlStateManager.pushMatrix();
        GlStateManager.translate(px, py, 0.0f);
        GlStateManager.scale(sc, sc, 1.0f);

        RenderUtils.rect(0.0f, 0.0f, PANEL_W, panelH, 0xB4000000);
        RenderUtils.outline(0.0f, 0.0f, PANEL_W, panelH, 0xFF2B2B2B);
        RenderUtils.rect(0.0f, 0.0f, 2.0f, panelH, accent);

        float maxText = PANEL_W - PAD * 2.0f - 4.0f;
        float ty = PAD;
        String tTitle = MoonRender.trim(MoonFonts.BODY, title, maxText);
        MoonFonts.BODY.drawString(tTitle, PAD + 2.0f, ty, white);
        ty += titleH + 2.0f;
        String sub = artist;
        if (!STATE.playing) {
            sub = sub.isEmpty() ? "paused" : sub + "  -  paused";
        }
        if (!sub.isEmpty()) {
            MoonFonts.SMALL.drawString(MoonRender.trim(MoonFonts.SMALL, sub, maxText), PAD + 2.0f, ty, dim);
        }
        ty += lineH;

        if (progressOn) {
            float barX = PAD + 2.0f;
            float barW = PANEL_W - PAD * 2.0f - 4.0f;
            float barY = ty + 3.0f;
            RenderUtils.rect(barX, barY, barX + barW, barY + 2.0f, 0xFF343434);
            float frac = dur > 0L ? Math.max(0.0f, Math.min(1.0f, (float) pos / (float) dur)) : 0.0f;
            if (frac > 0.0f) {
                RenderUtils.rect(barX, barY, barX + barW * frac, barY + 2.0f, accent);
            }
            MoonFonts.TINY.drawString(formatTime(pos), barX, barY + 5.0f, faint);
            String right = formatTime(dur);
            MoonFonts.TINY.drawString(right, barX + barW - MoonFonts.TINY.getWidth(right), barY + 5.0f, faint);
            ty += progressBlock;
        }

        if (lyricsOn) {
            ty += 8.0f;
            if (lrc != null && curIdx >= 0) {
                for (int i = first; i <= last; i++) {
                    LyricLine ll = lrc.get(i);
                    boolean current = i == curIdx;
                    float lx = PAD + (current ? 8.0f : 12.0f);
                    float limit = PANEL_W - lx - PAD;
                    String row = MoonRender.trim(MoonFonts.SMALL, ll.text, limit);
                    if (current) {
                        RenderUtils.rect(PAD + 2.0f, ty - 5.0f, PAD + 5.0f, ty - 1.0f, accent);
                        MoonFonts.SMALL.drawString(row, lx, ty, accent);
                    } else {
                        MoonFonts.SMALL.drawString(row, lx, ty, dim);
                    }
                    ty += lineH + 1.0f;
                }
            } else {
                String msg;
                String key = trackKey;
                if (key.isEmpty()) {
                    msg = "";
                } else if (PENDING.contains(key) || currentLyrics == null) {
                    msg = "loading lyrics...";
                } else {
                    msg = "no synced lyrics";
                }
                if (!msg.isEmpty()) {
                    MoonFonts.SMALL.drawString(msg, PAD + 8.0f, ty, faint);
                }
            }
        }

        RenderUtils.resetColor();
        GlStateManager.popMatrix();
    }

    private static String formatTime(long ms) {
        long total = Math.max(0L, ms / 1000L);
        long m = total / 60L;
        long s = total % 60L;
        return (m < 10 ? "0" : "") + m + ":" + (s < 10 ? "0" : "") + s;
    }
}
