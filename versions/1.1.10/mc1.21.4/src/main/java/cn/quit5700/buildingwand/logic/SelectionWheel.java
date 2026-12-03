package cn.quit5700.buildingwand.logic;

/** Shared wheel geometry for grid points, selection faces and whole previews. */
public final class SelectionWheel {
    private SelectionWheel() {}

    public static int axis(double x, double y, double z) {
        if (Math.abs(x) >= Math.abs(y) && Math.abs(x) >= Math.abs(z)) return 0;
        return Math.abs(y) >= Math.abs(z) ? 1 : 2;
    }

    /** Returns axis * 2 + side (zero for low and one for high), or -1 if missed. */
    public static int face(double[] eye, double[] direction, int[] low, int[] high) {
        double near = Double.NEGATIVE_INFINITY, far = Double.POSITIVE_INFINITY;
        int entry = -1, exit = -1;
        for (int i = 0; i < 3; i++) {
            double d = direction[i];
            if (Math.abs(d) < 1e-10) {
                if (eye[i] < low[i] || eye[i] > high[i] + 1.0) return -1;
                continue;
            }
            int side = d > 0 ? 0 : 1;
            double a = (low[i] - eye[i]) / d, b = (high[i] + 1.0 - eye[i]) / d;
            if (Math.min(a, b) > near) { near = Math.min(a, b); entry = 2*i+side; }
            if (Math.max(a, b) < far) { far = Math.max(a, b); exit = 2*i+1-side; }
            if (near > far) return -1;
        }
        return far < 0 ? -1 : near >= 0 ? entry : exit;
    }
}
