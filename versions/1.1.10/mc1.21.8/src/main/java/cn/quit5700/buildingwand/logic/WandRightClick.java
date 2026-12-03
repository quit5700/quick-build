package cn.quit5700.buildingwand.logic;

public final class WandRightClick {
    private static final long WINDOW_NANOS = 275_000_000L;

    public enum Action { NONE, SINGLE, RESET }

    private Object held;
    private boolean pending;
    private long firstPress;

    public Action update(Object wand, boolean pressed, long now) {
        if (held != wand) {
            held = wand;
            pending = false;
        }
        if (wand == null) return Action.NONE;
        if (pending && now - firstPress >= WINDOW_NANOS) {
            pending = pressed;
            if (pressed) firstPress = now;
            return Action.SINGLE;
        }
        if (!pressed) return Action.NONE;
        if (pending) {
            pending = false;
            return Action.RESET;
        }
        firstPress = now;
        pending = true;
        return Action.NONE;
    }
}
