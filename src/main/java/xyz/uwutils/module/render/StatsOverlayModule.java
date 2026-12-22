package xyz.uwutils.module.render;

import net.minecraftforge.client.event.ClientChatReceivedEvent;
import xyz.uwutils.client.MushStats;
import xyz.uwutils.gui.StatsOverlayEditor;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.module.ModuleManager;
import xyz.uwutils.module.setting.ButtonSetting;
import xyz.uwutils.module.setting.SliderSetting;
import xyz.uwutils.util.RenderUtils;
import xyz.uwutils.util.Theme;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MUSH stats table, ported from KC-Overlay's PlayerTable. Players are picked up
 * from chat lines (room join/leave, final kill, comma lists, /jogando), each one
 * is looked up through MushStats on a worker thread, and the table is drawn on
 * the HUD in the render category.
 */
public class StatsOverlayModule extends Module {
    public static StatsOverlayModule instance;

    public static SliderSetting statsTypeSetting;
    public static ButtonSetting showWs, showWlr, showFkdr, showKdr, showWins, showLosses, showBans, editPosition;

    /** Negative offsetX keeps the overlay pinned to the right edge; 4px margin. */
    public static final int RIGHT_ANCHOR = -1;
    public static final int DEFAULT_Y = 30;
    public static final int EDGE_MARGIN = 4;
    public static int offsetX = RIGHT_ANCHOR;
    public static int offsetY = DEFAULT_Y;

    /** Top-left the overlay will be drawn at for a given table width. */
    public static int resolvedX(int panelWidth) {
        if (offsetX < 0) {
            return Math.max(0, RenderUtils.scaledWidth - panelWidth - EDGE_MARGIN);
        }
        return Math.max(0, Math.min(Math.max(0, RenderUtils.scaledWidth - panelWidth), offsetX));
    }

    /** Bounds of the last frame drawn, read by the position editor. */
    public static int boundsX, boundsY, boundsW, boundsH;

    private static final int MAX_PLAYERS = 32;
    private static final int MAX_ROWS = 24;
    private static final int ROW_H = 10;
    private static final int PAD = 4;
    private static final int COL_GAP = 4;

    private static final int GRAY = 0xFFAAAAAA;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int RED = 0xFFFF0000;
    private static final int ORANGE = 0xFFFF8000;
    private static final int PURPLE = 0xFFC800C8;
    private static final int YELLOW = 0xFFFFFF00;

    private static final int KIND_WS = 0, KIND_WLR = 1, KIND_FKDR = 2, KIND_POINTS = 3, KIND_KDR = 4, KIND_WINS = 5, KIND_LOSSES = 6;

    private static final LinkedHashMap<String, String> players = new LinkedHashMap<String, String>();
    private static MushStats.Mode mode = MushStats.Mode.BEDWARS_ALL;

    private static final class Column {
        final String label;
        final int kind;

        Column(String label, int kind) {
            this.label = label;
            this.kind = kind;
        }
    }

    private static final class Cell {
        final String text;
        final int color;

        Cell(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    public StatsOverlayModule(int key) {
        super("Stats Overlay", Category.render, key);
        instance = this;
    }

    public void link() {
        statsTypeSetting = (SliderSetting) ModuleManager.setting(this, "Stats type");
        showWs = (ButtonSetting) ModuleManager.setting(this, "Show WS");
        showWlr = (ButtonSetting) ModuleManager.setting(this, "Show WLR");
        showFkdr = (ButtonSetting) ModuleManager.setting(this, "Show FKDR");
        showKdr = (ButtonSetting) ModuleManager.setting(this, "Show KDR");
        showWins = (ButtonSetting) ModuleManager.setting(this, "Show wins");
        showLosses = (ButtonSetting) ModuleManager.setting(this, "Show losses");
        showBans = (ButtonSetting) ModuleManager.setting(this, "Show bans");
        editPosition = (ButtonSetting) ModuleManager.setting(this, "Edit position");
    }

    @Override
    public void guiButtonToggled(ButtonSetting b) {
        if (b == editPosition) {
            mc.displayGuiScreen(new StatsOverlayEditor());
        }
    }

    @Override
    public void guiUpdate() {
        if (statsTypeSetting != null) {
            int index = (int) statsTypeSetting.getInput();
            MushStats.Mode[] modes = MushStats.Mode.values();
            mode = modes[Math.max(0, Math.min(modes.length - 1, index))];
        }
    }

    @Override
    public void onEnable() {
        guiUpdate();
    }

    @Override
    public void onDisable() {
        players.clear();
    }

    // ---- player discovery -------------------------------------------------

    private static boolean validName(String token) {
        if (token == null) {
            return false;
        }
        int n = token.length();
        if (n < 1 || n > 16) {
            return false;
        }
        for (int i = 0; i < n; ++i) {
            char c = token.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String tokenBefore(String line, String marker) {
        int at = line.indexOf(marker);
        if (at <= 0) {
            return null;
        }
        String head = line.substring(0, at).trim();
        int space = head.lastIndexOf(' ');
        String token = space < 0 ? head : head.substring(space + 1);
        return validName(token) ? token : null;
    }

    private static void addPlayer(String name) {
        if (!validName(name)) {
            return;
        }
        String key = name.toLowerCase(Locale.ROOT);
        if (players.containsKey(key)) {
            return;
        }
        if (players.size() >= MAX_PLAYERS) {
            String oldest = players.keySet().iterator().next();
            players.remove(oldest);
        }
        players.put(key, name);
        MushStats.request(name, mode);
    }

    private static void removePlayer(String name) {
        if (name == null) {
            return;
        }
        players.remove(name.toLowerCase(Locale.ROOT));
    }

    private static void addList(String body) {
        String[] parts = body.split(",");
        if (parts.length == 0) {
            return;
        }
        List<String> valid = new ArrayList<String>();
        for (String part : parts) {
            String token = part.trim();
            if (token.startsWith("+")) {
                token = token.substring(1).trim();
            }
            if (token.isEmpty()) {
                continue;
            }
            String lower = token.toLowerCase(Locale.ROOT);
            if (lower.equals("remove") || lower.equals("remover") || lower.equals("list") || lower.equals("lista")) {
                continue;
            }
            if (!validName(token)) {
                return;
            }
            valid.add(token);
        }
        for (String token : valid) {
            addPlayer(token);
        }
    }

    @Override
    public void onChat(ClientChatReceivedEvent e, String s) {
        if (s == null || s.isEmpty()) {
            return;
        }
        if (s.contains("entrou na sala")) {
            String name = tokenBefore(s, "entrou");
            if (name != null) {
                addPlayer(name);
            }
            return;
        }
        if (s.contains("saiu da sala")) {
            removePlayer(tokenBefore(s, "saiu"));
            return;
        }
        if (s.contains("KILL FINAL") && s.contains("morreu")) {
            removePlayer(tokenBefore(s, "morreu"));
            return;
        }
        if (s.contains("Enviando para")) {
            players.clear();
            return;
        }
        if (s.contains("Jogadores") && s.contains("):")) {
            int at = s.indexOf("):");
            if (at >= 0 && at + 2 <= s.length()) {
                addList(s.substring(at + 2).replace(" ", "").replace("+", ""));
            }
            return;
        }
        if (s.indexOf(',') >= 0 && s.indexOf(':') < 0 && s.indexOf('.') < 0
                && s.indexOf('(') < 0 && s.indexOf(')') < 0 && s.indexOf('!') < 0 && s.indexOf('+') < 0
                && s.indexOf('<') < 0 && s.indexOf('>') < 0) {
            addList(s);
        }
    }

    // ---- colour thresholds (KC-Overlay util.ts) ---------------------------

    private static int wsColor(int ws) {
        if (ws < 5) return GRAY;
        if (ws < 10) return WHITE;
        if (ws < 20) return ORANGE;
        if (ws < 50) return RED;
        return PURPLE;
    }

    private static int wlrColor(float wlr) {
        if (wlr < 1.0f) return GRAY;
        if (wlr < 2.0f) return WHITE;
        if (wlr < 3.0f) return ORANGE;
        if (wlr < 5.0f) return RED;
        return PURPLE;
    }

    private static int fkdrColor(float fkdr) {
        if (fkdr < 2.0f) return GRAY;
        if (fkdr < 5.0f) return WHITE;
        if (fkdr < 10.0f) return ORANGE;
        if (fkdr < 15.0f) return RED;
        return PURPLE;
    }

    private static int kdrColor(float kdr) {
        if (kdr < 1.0f) return GRAY;
        if (kdr < 1.5f) return WHITE;
        if (kdr < 2.0f) return ORANGE;
        if (kdr < 3.0f) return RED;
        return PURPLE;
    }

    private static int winsColor(long wins) {
        if (wins < 1000L) return GRAY;
        if (wins < 2000L) return WHITE;
        if (wins < 5000L) return ORANGE;
        if (wins < 10000L) return RED;
        return PURPLE;
    }

    private static String ratio(float value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static Cell cell(Column column, MushStats.Entry entry) {
        if (entry == null) {
            return new Cell("-", GRAY);
        }
        switch (column.kind) {
            case KIND_WS:
                return new Cell(entry.winstreak == 0 ? "-" : String.valueOf(entry.winstreak), wsColor(entry.winstreak));
            case KIND_WLR:
                return new Cell(ratio(entry.winrate), wlrColor(entry.winrate));
            case KIND_FKDR:
                return new Cell(ratio(entry.fkdr), fkdrColor(entry.fkdr));
            case KIND_POINTS:
                return new Cell(String.valueOf(entry.points), WHITE);
            case KIND_KDR:
                return new Cell(ratio(entry.kdr), kdrColor(entry.kdr));
            case KIND_WINS:
                return new Cell(String.valueOf(entry.wins), winsColor(entry.wins));
            case KIND_LOSSES:
                return new Cell(String.valueOf(entry.losses), GRAY);
            default:
                return new Cell("-", GRAY);
        }
    }

    private static List<Column> columns() {
        List<Column> list = new ArrayList<Column>();
        if (showWs.isToggled()) {
            list.add(new Column("WS", KIND_WS));
        }
        if (showWlr.isToggled()) {
            list.add(new Column("WLR", KIND_WLR));
        }
        if (mode.bedwars && showFkdr.isToggled()) {
            list.add(new Column("FKDR", KIND_FKDR));
        } else if (mode.bridge) {
            list.add(new Column("Pontos", KIND_POINTS));
        }
        if (showKdr.isToggled()) {
            list.add(new Column("KDR", KIND_KDR));
        }
        if (showWins.isToggled()) {
            list.add(new Column("Vit\u00f3rias", KIND_WINS));
        }
        if (showLosses.isToggled()) {
            list.add(new Column("Derrotas", KIND_LOSSES));
        }
        return list;
    }

    private static List<Cell> nameSegments(String name, MushStats.Entry entry) {
        List<Cell> segs = new ArrayList<Cell>();
        if (entry == null) {
            segs.add(new Cell(name, GRAY));
            segs.add(new Cell(" ...", GRAY));
            return segs;
        }
        if (entry.nicked) {
            segs.add(new Cell("[nicked]", YELLOW));
            segs.add(new Cell(" " + entry.username, entry.nameColor));
            return segs;
        }
        int levelColor = entry.levelColor >= 0 ? entry.levelColor : GRAY;
        segs.add(new Cell("[" + entry.level, levelColor));
        if (entry.symbol != null && !entry.symbol.isEmpty()) {
            segs.add(new Cell(entry.symbol, levelColor));
        }
        segs.add(new Cell("]", levelColor));
        segs.add(new Cell(" " + entry.username, entry.nameColor));
        if (entry.clan != null) {
            segs.add(new Cell(" [" + entry.clan + "]", entry.clanColor));
        }
        if (entry.possibleCheater) {
            segs.add(new Cell(" !", RED));
        }
        if (mode.bedwars && entry.finalDeaths > 0L) {
            float sniper = (float) entry.losses / (float) entry.finalDeaths;
            if (sniper > 2.0f) {
                segs.add(new Cell(" x", RED));
            } else if (sniper > 1.5f) {
                segs.add(new Cell(" x", ORANGE));
            }
        }
        if (entry.muted) {
            segs.add(new Cell(" ~", GRAY));
        }
        if (showBans.isToggled() && entry.bans > 0) {
            segs.add(new Cell(" " + entry.bans, WHITE));
        }
        return segs;
    }

    private static int segmentsWidth(List<Cell> segs) {
        int w = 0;
        for (Cell c : segs) {
            w += mc.fontRendererObj.getStringWidth(c.text);
        }
        return w;
    }

    // ---- drawing ----------------------------------------------------------

    public static void render() {
        if (mc.fontRendererObj == null) {
            return;
        }
        int count = Math.min(players.size(), MAX_ROWS);
        List<String> names = new ArrayList<String>(count);
        MushStats.Entry[] entries = new MushStats.Entry[count];
        int it = 0;
        for (Map.Entry<String, String> e : players.entrySet()) {
            if (it >= count) {
                break;
            }
            names.add(e.getValue());
            MushStats.request(e.getValue(), mode);
            entries[it] = MushStats.get(e.getValue(), mode);
            ++it;
        }

        List<Column> cols = columns();
        List<List<Cell>> rows = new ArrayList<List<Cell>>(count);
        Cell[][] cells = new Cell[count][cols.size()];
        int nameWidth = 0;
        int[] colWidth = new int[cols.size()];
        for (int c = 0; c < cols.size(); ++c) {
            colWidth[c] = mc.fontRendererObj.getStringWidth(cols.get(c).label);
        }
        for (int r = 0; r < count; ++r) {
            List<Cell> segs = nameSegments(names.get(r), entries[r]);
            rows.add(segs);
            nameWidth = Math.max(nameWidth, segmentsWidth(segs));
            for (int c = 0; c < cols.size(); ++c) {
                cells[r][c] = cell(cols.get(c), entries[r]);
                colWidth[c] = Math.max(colWidth[c], mc.fontRendererObj.getStringWidth(cells[r][c].text));
            }
        }
        nameWidth = Math.max(nameWidth, mc.fontRendererObj.getStringWidth("Jogadores"));
        int tableWidth = 0;
        for (int c = 0; c < cols.size(); ++c) {
            tableWidth += colWidth[c] + COL_GAP;
        }

        String header;
        if (!names.isEmpty() && allPending(entries) && MushStats.pendingCount() > 0) {
            header = "Carregando jogadores...";
        } else if (MushStats.backoffSeconds() > 0) {
            header = "Espere " + MushStats.backoffSeconds() + " segundos.";
        } else if (names.isEmpty()) {
            header = mode.label + " - aguardando jogadores";
        } else {
            header = names.size() + " jogadores (" + mode.label + ")";
        }
        // The title gets its own row; it used to share the column-label row and
        // painted over the first stat header whenever it was wider than a name.
        int titleWidth = mc.fontRendererObj.getStringWidth(header);
        int panelW = Math.max(PAD + nameWidth + COL_GAP + tableWidth + PAD,
                titleWidth + PAD * 2);
        int panelH = PAD + ROW_H * 2 + count * ROW_H + PAD;
        int x = resolvedX(panelW);
        int y = Math.max(0, Math.min(Math.max(0, RenderUtils.scaledHeight - panelH), offsetY));

        boundsX = x;
        boundsY = y;
        boundsW = panelW;
        boundsH = panelH;

        // gamesense slab: flat near-black, 1px hard border, accent top strip.
        RenderUtils.rect((float) x, (float) y, (float) (x + panelW), (float) (y + panelH), 0xB4000000);
        RenderUtils.outline((float) x, (float) y, (float) (x + panelW), (float) (y + panelH), 0x33FFFFFF);
        RenderUtils.rect((float) x, (float) y, (float) (x + panelW), (float) (y + 2), Theme.getRGB(0.0));

        mc.fontRendererObj.drawStringWithShadow(header, (float) (x + PAD), (float) (y + PAD), GRAY);

        int colX = x + PAD + nameWidth + COL_GAP;
        for (int c = 0; c < cols.size(); ++c) {
            int w = colWidth[c];
            mc.fontRendererObj.drawStringWithShadow(cols.get(c).label,
                    (float) (colX + w - mc.fontRendererObj.getStringWidth(cols.get(c).label)),
                    (float) (y + PAD + ROW_H), GRAY);
            colX += w + COL_GAP;
        }

        for (int r = 0; r < count; ++r) {
            int rowY = y + PAD + ROW_H * (r + 2);
            int tx = x + PAD;
            for (Cell seg : rows.get(r)) {
                mc.fontRendererObj.drawStringWithShadow(seg.text, (float) tx, (float) rowY, seg.color);
                tx += mc.fontRendererObj.getStringWidth(seg.text);
            }
            int cx = x + PAD + nameWidth + COL_GAP;
            for (int c = 0; c < cols.size(); ++c) {
                Cell cell = cells[r][c];
                mc.fontRendererObj.drawStringWithShadow(cell.text,
                        (float) (cx + colWidth[c] - mc.fontRendererObj.getStringWidth(cell.text)),
                        (float) rowY, cell.color);
                cx += colWidth[c] + COL_GAP;
            }
        }
    }

    private static boolean allPending(MushStats.Entry[] entries) {
        for (MushStats.Entry e : entries) {
            if (e != null) {
                return false;
            }
        }
        return true;
    }
}
