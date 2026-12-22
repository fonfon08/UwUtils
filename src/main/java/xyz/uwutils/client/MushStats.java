package xyz.uwutils.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * MUSH player stats, ported from KC-Overlay. Fetches
 * https://mush.com.br/api/player/&lt;name&gt; on two daemon workers, caches the raw
 * response for five minutes, parses the per-mode fields on demand and backs
 * off for a minute when the API reports the rate limit is spent.
 *
 * Cache layout: raws holds the parsed response per lower-cased name, entries
 * holds the per-mode projection keyed name|mode. Nothing blocks the caller;
 * request() returns immediately and get() returns null until the fetch lands.
 */
public final class MushStats {
    public enum Mode {
        BEDWARS_ALL("Bedwars Geral", "bedwars", "", true, false),
        BEDWARS_SOLO("Bedwars Solo", "bedwars", "solo_", true, false),
        BEDWARS_DOUBLES("Bedwars Duplas", "bedwars", "doubles_", true, false),
        BEDWARS_TRIOS("Bedwars Trios", "bedwars", "3v3v3v3_", true, false),
        BEDWARS_QUADS("Bedwars Quartetos", "bedwars", "4v4v4v4_", true, false),
        BEDWARS_1V1("Bedwars 1v1", "bedwars", "1v1_", true, false),
        BEDWARS_2V2("Bedwars 2v2", "bedwars", "2v2_", true, false),
        THE_BRIDGE("The Bridge", "duels", "bridge_", false, true),
        FIREBALL_FIGHT("Fireball Fight", "duels", "fireball_fight_", false, false),
        BED_FIGHT("Bed Fight", "duels", "bed_fight_", false, false),
        UHC("UHC", "duels", "uhc_", false, false),
        SKYWARS("Skywars", "skywars_r1", "", false, false);

        public final String label;
        public final String statKey;
        public final String prefix;
        public final boolean bedwars;
        public final boolean bridge;

        Mode(String label, String statKey, String prefix, boolean bedwars, boolean bridge) {
            this.label = label;
            this.statKey = statKey;
            this.prefix = prefix;
            this.bedwars = bedwars;
            this.bridge = bridge;
        }

        public String badgeKey() {
            return this.prefix.isEmpty() ? "level_badge" : this.prefix + "level_badge";
        }
    }

    public static final class Entry {
        public final String username;
        public final boolean nicked;
        public final long fetchedAt;
        public final int level;
        public final String symbol;
        public final int levelColor;
        public final int nameColor;
        public final String clan;
        public final int clanColor;
        public final boolean possibleCheater;
        public final boolean muted;
        public final int bans;
        public final int winstreak;
        public final float winrate;
        public final float fkdr;
        public final float kdr;
        public final long wins;
        public final long losses;
        public final long kills;
        public final long deaths;
        public final long finalKills;
        public final long finalDeaths;
        public final long points;

        Entry(String username, boolean nicked, long fetchedAt, int level, String symbol,
                int levelColor, int nameColor, String clan, int clanColor, boolean possibleCheater,
                boolean muted, int bans, int winstreak, float winrate, float fkdr, float kdr,
                long wins, long losses, long kills, long deaths, long finalKills,
                long finalDeaths, long points) {
            this.username = username;
            this.nicked = nicked;
            this.fetchedAt = fetchedAt;
            this.level = level;
            this.symbol = symbol;
            this.levelColor = levelColor;
            this.nameColor = nameColor;
            this.clan = clan;
            this.clanColor = clanColor;
            this.possibleCheater = possibleCheater;
            this.muted = muted;
            this.bans = bans;
            this.winstreak = winstreak;
            this.winrate = winrate;
            this.fkdr = fkdr;
            this.kdr = kdr;
            this.wins = wins;
            this.losses = losses;
            this.kills = kills;
            this.deaths = deaths;
            this.finalKills = finalKills;
            this.finalDeaths = finalDeaths;
            this.points = points;
        }
    }

    private static final class Raw {
        final long fetchedAt;
        final boolean nicked;
        final JsonObject response;

        Raw(long fetchedAt, boolean nicked, JsonObject response) {
            this.fetchedAt = fetchedAt;
            this.nicked = nicked;
            this.response = response;
        }
    }

    private static final String API = "https://mush.com.br/api/player/";
    private static final long CACHE_TTL_MS = 300_000L;
    private static final long FAIL_TTL_MS = 45_000L;
    private static final long RATE_LIMIT_BACKOFF_MS = 60_000L;
    private static final int MAX_QUEUE = 64;
    private static final int MAX_BODY = 2 * 1024 * 1024;

    private static final ConcurrentHashMap<String, Raw> raws = new ConcurrentHashMap<String, Raw>();
    private static final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<String, Entry>();
    private static final Set<String> pending = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final ConcurrentHashMap<String, Long> failedUntil = new ConcurrentHashMap<String, Long>();
    private static volatile long rateLimitedUntil;

    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(2, 2, 30L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(MAX_QUEUE), new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "uwutils-mush-stats");
                    t.setDaemon(true);
                    return t;
                }
            });

    private MushStats() {
    }

    /** Lower-cased cache key, or empty when the name is not a legal Minecraft name. */
    private static String key(String name) {
        if (name == null) {
            return "";
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.length() > 16) {
            return "";
        }
        for (int i = 0; i < trimmed.length(); ++i) {
            char c = trimmed.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return "";
            }
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    public static boolean request(String name, Mode mode) {
        final String key = key(name);
        if (key.isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        Raw raw = raws.get(key);
        if (raw != null && now - raw.fetchedAt < CACHE_TTL_MS) {
            return false;
        }
        if (now < rateLimitedUntil) {
            return false;
        }
        Long fail = failedUntil.get(key);
        if (fail != null && now < fail) {
            return false;
        }
        if (!pending.add(key)) {
            return false;
        }
        final String display = name.trim();
        try {
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        Raw fetched = fetch(display);
                        raws.put(key, fetched);
                        failedUntil.remove(key);
                    } catch (Throwable throwable) {
                        failedUntil.put(key, System.currentTimeMillis() + FAIL_TTL_MS);
                    } finally {
                        pending.remove(key);
                    }
                }
            });
        } catch (Throwable throwable) {
            pending.remove(key);
            return false;
        }
        return true;
    }

    public static Entry get(String name, Mode mode) {
        String key = key(name);
        if (key.isEmpty() || mode == null) {
            return null;
        }
        Raw raw = raws.get(key);
        if (raw == null) {
            return null;
        }
        String entryKey = key + "|" + mode.ordinal();
        Entry entry = entries.get(entryKey);
        if (entry != null && entry.fetchedAt == raw.fetchedAt) {
            return entry;
        }
        entry = parse(name.trim(), raw, mode);
        entries.put(entryKey, entry);
        return entry;
    }

    public static int pendingCount() {
        return pending.size();
    }

    /** Whole seconds left on the rate-limit backoff, or 0 when clear. */
    public static int backoffSeconds() {
        long left = rateLimitedUntil - System.currentTimeMillis();
        return left <= 0L ? 0 : (int) ((left + 999L) / 1000L);
    }

    public static void invalidate() {
        raws.clear();
        entries.clear();
        failedUntil.clear();
        rateLimitedUntil = 0L;
    }

    private static Raw fetch(String name) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                API + URLEncoder.encode(name, "UTF-8")).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(8000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "uwutils-client");
        try {
            int status = connection.getResponseCode();
            noteRateLimit(connection.getHeaderField("X-RateLimit-Remaining"));
            if (status != 200) {
                throw new IOException("HTTP " + status);
            }
            InputStream stream = connection.getInputStream();
            String body = read(stream);
            JsonElement parsed = new JsonParser().parse(body);
            if (parsed == null || !parsed.isJsonObject()) {
                throw new IOException("bad body");
            }
            JsonObject root = parsed.getAsJsonObject();
            long now = System.currentTimeMillis();
            if (!bool(root, "success", false)) {
                return new Raw(now, true, null);
            }
            JsonObject response = obj(root, "response");
            if (response == null) {
                return new Raw(now, true, null);
            }
            return new Raw(now, false, response);
        } finally {
            connection.disconnect();
        }
    }

    private static void noteRateLimit(String header) {
        if (header == null) {
            return;
        }
        try {
            int remaining = Integer.parseInt(header.trim());
            if (remaining < 1) {
                rateLimitedUntil = System.currentTimeMillis() + RATE_LIMIT_BACKOFF_MS;
            }
        } catch (NumberFormatException ignored) {
        }
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) {
            throw new IOException("empty stream");
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int n;
            while ((n = reader.read(buffer)) > 0) {
                sb.append(buffer, 0, n);
                if (sb.length() > MAX_BODY) {
                    throw new IOException("body too large");
                }
            }
        }
        return sb.toString();
    }

    private static Entry nicked(String username, long fetchedAt) {
        return new Entry(username, true, fetchedAt, 999, "?", 0x00FFFF, 0xFFFF00,
                null, 0xFFFFFF, false, false, 0, 0, 0.0f, 0.0f, 0.0f,
                0L, 0L, 0L, 0L, 0L, 0L, 0L);
    }

    private static Entry parse(String username, Raw raw, Mode mode) {
        if (raw.nicked || raw.response == null) {
            return nicked(username, raw.fetchedAt);
        }
        JsonObject r = raw.response;
        JsonObject account = obj(r, "account");
        boolean connected = bool(r, "connected", false);
        boolean banned = bool(r, "banned", false);
        boolean muted = bool(r, "muted", false);
        int bans = (int) number(r, "ban_blacklist_count", 0.0);
        String accountType = str(account, "type", "premium");
        // KC-Overlay treats a premium account that is banned and offline as a /nick disguise.
        if ("premium".equals(accountType) && !connected && banned) {
            return nicked(username, raw.fetchedAt);
        }

        JsonObject rank = obj(r, "rank_tag");
        int nameColor = hexColor(str(rank, "color", "#aaaaaa"), 0xAAAAAA);
        JsonObject clanObj = obj(r, "clan");
        String clan = clanObj == null ? null : str(clanObj, "tag", null);
        if (clan != null && clan.isEmpty()) {
            clan = null;
        }
        int clanColor = hexColor(str(clanObj, "tag_color", "#ffffff"), 0xFFFFFF);
        long first = (long) number(r, "first_login", 0.0);
        long last = (long) number(r, "last_login", 9999999999999.0);
        boolean cheater = last - first < 7200000L;

        JsonObject stats = obj(r, "stats");
        JsonObject group = stats == null ? null : obj(stats, mode.statKey);
        JsonObject badge = group == null ? null : obj(group, mode.badgeKey());
        String format = str(badge, "format", "");
        int level = group == null ? -1 : (int) number(group, "level", -1.0);
        if (level < 0) {
            level = firstInt(format);
        }
        String symbol = str(badge, "symbol", null);
        if (symbol == null || symbol.isEmpty()) {
            symbol = firstSymbol(format);
        }
        int levelColor = hexColor(str(badge, "hex_color", ""), -1);
        if (levelColor < 0) {
            levelColor = formatColor(format);
        }

        int ws = group == null ? 0 : (int) number(group, mode.prefix + "winstreak", 0.0);
        long wins = group == null ? 0L : (long) number(group, mode.prefix + "wins", 0.0);
        long losses = group == null ? 0L : (long) number(group, mode.prefix + "losses", 0.0);
        long kills = group == null ? 0L : (long) number(group, mode.prefix + "kills", 0.0);
        long deaths = group == null ? 0L : (long) number(group, mode.prefix + "deaths", 0.0);
        long finalKills = mode.bedwars && group != null
                ? (long) number(group, mode.prefix + "final_kills", 0.0) : 0L;
        long finalDeaths = mode.bedwars && group != null
                ? (long) number(group, mode.prefix + "final_deaths", 0.0) : 0L;
        long points = mode.bridge && group != null
                ? (long) number(group, mode.prefix + "points", 0.0) : 0L;

        float winrate = ratio(wins, losses);
        float fkdr = mode.bedwars ? ratio(finalKills, finalDeaths) : 0.0f;
        float kdr = ratio(kills, deaths);

        return new Entry(username, false, raw.fetchedAt, level, symbol, levelColor, nameColor,
                clan, clanColor, cheater, muted, bans, ws, winrate, fkdr, kdr,
                wins, losses, kills, deaths, finalKills, finalDeaths, points);
    }

    private static float ratio(long numerator, long denominator) {
        if (denominator <= 0L) {
            return 0.0f;
        }
        float value = (float) numerator / (float) denominator;
        if (Float.isNaN(value) || Float.isInfinite(value)) {
            return 0.0f;
        }
        return value;
    }

    private static int firstInt(String text) {
        int value = 0;
        boolean found = false;
        for (int i = 0; i < text.length(); ++i) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                value = value * 10 + (c - '0');
                found = true;
            } else if (found) {
                break;
            }
        }
        return value;
    }

    private static String firstSymbol(String format) {
        for (int i = 0; i < format.length(); ++i) {
            char c = format.charAt(i);
            if (c == '&' || c == '\u00a7') {
                continue;
            }
            boolean plain = (c < 128 && Character.isLetterOrDigit(c))
                    || Character.isWhitespace(c)
                    || (c >= 33 && c <= 47) || (c >= 58 && c <= 64) || (c >= 91 && c <= 96) || (c >= 123 && c <= 126);
            if (!plain) {
                return String.valueOf(c);
            }
        }
        return "\u272a";
    }

    private static int formatColor(String format) {
        for (int i = 0; i + 1 < format.length(); ++i) {
            char c = format.charAt(i);
            if (c == '&' || c == '\u00a7') {
                return mcColor(format.charAt(i + 1));
            }
        }
        return 0xAAAAAA;
    }

    public static int mcColor(char code) {
        switch (Character.toLowerCase(code)) {
            case '0': return 0x000000;
            case '1': return 0x0000AA;
            case '2': return 0x00AA00;
            case '3': return 0x00AAAA;
            case '4': return 0xAA0000;
            case '5': return 0xAA00AA;
            case '6': return 0xFFAA00;
            case '7': return 0xAAAAAA;
            case '8': return 0x555555;
            case '9': return 0x5555FF;
            case 'a': return 0x55FF55;
            case 'b': return 0x55FFFF;
            case 'c': return 0xFF5555;
            case 'd': return 0xFF55FF;
            case 'e': return 0xFFFF55;
            case 'f': return 0xFFFFFF;
            default: return 0xFFFFFF;
        }
    }

    private static int hexColor(String hex, int fallback) {
        if (hex == null) {
            return fallback;
        }
        String s = hex.trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        if (s.length() < 6) {
            return fallback;
        }
        try {
            return Integer.parseInt(s.substring(0, 6), 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static JsonObject obj(JsonObject o, String key) {
        if (o == null) {
            return null;
        }
        try {
            JsonElement e = o.get(key);
            if (e != null && e.isJsonObject()) {
                return e.getAsJsonObject();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static double number(JsonObject o, String key, double fallback) {
        if (o == null) {
            return fallback;
        }
        try {
            JsonElement e = o.get(key);
            if (e != null && e.isJsonPrimitive()) {
                return e.getAsDouble();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        if (o == null) {
            return fallback;
        }
        try {
            JsonElement e = o.get(key);
            if (e != null && e.isJsonPrimitive()) {
                return e.getAsBoolean();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private static String str(JsonObject o, String key, String fallback) {
        if (o == null) {
            return fallback;
        }
        try {
            JsonElement e = o.get(key);
            if (e != null && e.isJsonPrimitive()) {
                return e.getAsString();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }
}
