package xyz.uwutils.gui.moon;

/** Hover tooltip payload, rendered by the screen at the very end of the frame. */
public final class MoonTooltip {

    private final String title;
    private final String description;

    public MoonTooltip(String title, String description) {
        this.title = title;
        this.description = description;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }
}
