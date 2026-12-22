package xyz.uwutils.module.render;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import xyz.uwutils.module.Category;
import xyz.uwutils.module.Module;
import xyz.uwutils.util.RenderUtils;
import xyz.uwutils.util.Theme;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Clean replacement for the vanilla sidebar. Vanilla rendering is cancelled
 * through the GuiIngame hook while this module is lit; the panel draws the
 * same objective and rows, right-aligned and centred vertically.
 */
public class ScoreboardModule extends Module {
    public static ScoreboardModule instance;

    private static final int MAX_LINES = 15;
    private static final int PAD = 3;
    private static final int LINE_H = 10;

    public ScoreboardModule(int key) {
        super("Scoreboard", Category.render, key);
        instance = this;
    }

    public static boolean active() {
        return instance != null && instance.isEnabled();
    }

    public static void render() {
        if (!active() || mc.theWorld == null) {
            return;
        }
        Scoreboard board = mc.theWorld.getScoreboard();
        if (board == null) {
            return;
        }
        ScoreObjective objective = board.getObjectiveInDisplaySlot(1);
        if (objective == null) {
            return;
        }
        FontRenderer fr = mc.fontRendererObj;
        if (fr == null) {
            return;
        }

        Collection<Score> sorted = board.getSortedScores(objective);
        List<Score> rows = new ArrayList<Score>();
        for (Score score : sorted) {
            if (score.getPlayerName() == null || score.getPlayerName().startsWith("#")) {
                continue;
            }
            rows.add(score);
        }
        Collections.reverse(rows);
        if (rows.size() > MAX_LINES) {
            rows = rows.subList(0, MAX_LINES);
        }

        List<String> lines = new ArrayList<String>(rows.size());
        int width = 0;
        for (Score score : rows) {
            ScorePlayerTeam team = board.getPlayersTeam(score.getPlayerName());
            String line = ScorePlayerTeam.formatPlayerName(team, score.getPlayerName());
            lines.add(line);
            width = Math.max(width, fr.getStringWidth(line));
        }
        String title = objective.getDisplayName();
        int titleWidth = fr.getStringWidth(title);
        int panelWidth = Math.max(width, titleWidth) + PAD * 2;
        int panelHeight = PAD * 2 + LINE_H + lines.size() * LINE_H;
        int right = RenderUtils.scaledWidth;
        int x = Math.max(2, right - panelWidth - 2);
        int y = Math.max(2, (RenderUtils.scaledHeight - panelHeight) / 2);

        RenderUtils.rect((float) x, (float) y, (float) (x + panelWidth), (float) (y + panelHeight), 0x90000000);
        RenderUtils.outline((float) x, (float) y, (float) (x + panelWidth), (float) (y + panelHeight), 0x33FFFFFF);
        RenderUtils.rect((float) x, (float) y, (float) (x + panelWidth), (float) (y + 2), Theme.getRGB(0.0));

        int tx = x + (panelWidth - titleWidth) / 2;
        fr.drawStringWithShadow(title, (float) tx, (float) (y + PAD), 0xFFFFFFFF);
        for (int i = 0; i < lines.size(); ++i) {
            String line = lines.get(i);
            int lx = x + (panelWidth - fr.getStringWidth(line)) / 2;
            fr.drawStringWithShadow(line, (float) lx, (float) (y + PAD + LINE_H + i * LINE_H), 0xFFDDDDDD);
        }
    }
}
