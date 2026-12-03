package com.xerocode.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

public final class Draw {
    public static int argb(int a, int rgb) { return (a << 24) | (rgb & 0xFFFFFF); }
    public static int opaque(int rgb)      { return 0xFF000000 | (rgb & 0xFFFFFF); }

    public static int shade(int rgb, float t) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        if (t >= 0) {
            r += (int) ((255 - r) * t); g += (int) ((255 - g) * t); b += (int) ((255 - b) * t);
        } else {
            float k = 1 + t;
            r = (int) (r * k); g = (int) (g * k); b = (int) (b * k);
        }
        return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    public static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (clamp(r) << 16) | (clamp(g) << 8) | clamp(bl);
    }

    public static int mixArgb(int a, int b, float t) {
        int al = (int) (((a >>> 24) & 0xFF) + ((((b >>> 24) & 0xFF)) - ((a >>> 24) & 0xFF)) * t);
        return (clamp(al) << 24) | (mix(a, b, t) & 0xFFFFFF);
    }

    public static int readable(int rgb) {
        if (!Theme.LIGHT) return shade(rgb, 0.25f);
        return shade(rgb, isLight(rgb) ? -0.55f : -0.25f);
    }

    public static boolean isLight(int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000 > 150;
    }

    private static int clamp(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    private static Batch batch;

    public static void batch(Batch b) { batch = b; }
    public static Batch batch() { return batch; }

    public static boolean openBatch(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int quads) {
        if (batch != null || w <= 0 || h <= 0) return false;
        ScreenRectangle scissor = ctx.scissorStack.peek();
        ScreenRectangle box = new ScreenRectangle(x, y, w, h).transformMaxBounds(ctx.pose());
        ScreenRectangle bounds = scissor == null ? box : scissor.intersection(box);
        if (bounds == null) return false;
        batch = Batch.open(ctx, scissor, bounds, quads);
        return true;
    }

    private static void quad(GuiGraphicsExtractor ctx, int x0, int y0, int x1, int y1, int top, int bottom) {
        if (batch != null) { batch.quad(x0, y0, x1, y1, top, bottom); return; }
        if (top == bottom) ctx.fill(x0, y0, x1, y1, top);
        else ctx.fillGradient(x0, y0, x1, y1, top, bottom);
    }

    public static void rect(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int argb) {
        if (w <= 0 || h <= 0) return;
        quad(ctx, x, y, x + w, y + h, argb, argb);
    }

    static int arcInset(int r, int d) {
        if (r <= 0 || d >= r || d < 0) return 0;
        double dy = r - d - 0.5;
        double dx = Math.sqrt(Math.max(0, (double) r * r - dy * dy));
        return (int) Math.round(r - dx);
    }

    public static void roundRect(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                                 int tl, int tr, int br, int bl, int argb) {
        roundRectGrad(ctx, x, y, w, h, tl, tr, br, bl, argb, argb);
    }

    public static void round(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int r, int argb) {
        roundRectGrad(ctx, x, y, w, h, r, r, r, r, argb, argb);
    }

    public static void pill(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int argb) {
        pillGrad(ctx, x, y, w, h, argb, argb);
    }

    public static void pillGrad(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int top, int bottom) {
        int r = Math.min(h / 2, w / 2);
        roundRectGrad(ctx, x, y, w, h, r, r, r, r, top, bottom);
    }

    public static void dot(GuiGraphicsExtractor ctx, int x, int y, int argb) {
        round(ctx, x, y, 4, 4, 2, argb);
    }

    public static void roundRectGrad(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                                     int tl, int tr, int br, int bl, int top, int bottom) {
        rows(ctx, x, y, w, h, tl, tr, br, bl, 0, h, top, bottom);
    }

    static int insetLeft(int tl, int bl, int h, int dy) {
        int i = 0;
        if (dy < tl) i = Math.max(i, arcInset(tl, dy));
        if (dy >= h - bl) i = Math.max(i, arcInset(bl, h - 1 - dy));
        return i;
    }

    static int insetRight(int tr, int br, int h, int dy) {
        int i = 0;
        if (dy < tr) i = Math.max(i, arcInset(tr, dy));
        if (dy >= h - br) i = Math.max(i, arcInset(br, h - 1 - dy));
        return i;
    }

    static int colorAt(int top, int bottom, int h, int dy) {
        return h <= 1 || top == bottom ? top : mixArgb(top, bottom, dy / (float) (h - 1));
    }

    private static void rows(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                             int tl, int tr, int br, int bl, int from, int to,
                             int top, int bottom) {
        if (w <= 0 || h <= 0 || to <= from) return;
        boolean solid = top == bottom && (top >>> 24) == 0xFF;
        boolean whole = from == 0 && to == h;
        if (solid && whole && tl == tr && tr == br && br == bl) {
            concentric(ctx, x, y, w, h, tl, top);
            return;
        }
        int start = from;
        int pl = insetLeft(tl, bl, h, from), pr = insetRight(tr, br, h, from);
        for (int dy = from + 1; dy <= to; dy++) {
            int li = dy < to ? insetLeft(tl, bl, h, dy) : Integer.MIN_VALUE;
            int ri = dy < to ? insetRight(tr, br, h, dy) : Integer.MIN_VALUE;
            if (li == pl && ri == pr) continue;
            int x0 = x + pl, x1 = x + w - pr;
            if (x1 > x0) {
                int cA = colorAt(top, bottom, h, start), cB = colorAt(top, bottom, h, dy - 1);
                quad(ctx, x0, y + start, x1, y + dy, cA, cB);
            }
            start = dy;
            pl = li;
            pr = ri;
        }
    }

    private static void concentric(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int r, int argb) {
        int prev = -1;
        for (int dy = 0; dy <= h - 1 - dy; dy++) {
            int v = insetLeft(r, r, h, dy);
            if (v == prev) continue;
            prev = v;
            if (w - v > v) quad(ctx, x + v, y + dy, x + w - v, y + h - dy, argb, argb);
        }
    }

    public static void notch(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                             int tl, int tr, int br, int bl, int argb) {
        if (w <= 0 || h <= 0) return;
        for (int dy = 0; dy < h; dy++) {
            int li = insetLeft(tl, bl, h, dy), ri = insetRight(tr, br, h, dy);
            if (li > 0) rect(ctx, x, y + dy, li, 1, argb);
            if (ri > 0) rect(ctx, x + w - ri, y + dy, ri, 1, argb);
        }
    }

    public static void vgrad(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int top, int bottom) {
        if (w <= 0 || h <= 0) return;
        quad(ctx, x, y, x + w, y + h, top, bottom);
    }

    public static void hgrad(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int left, int right) {
        if (w <= 0 || h <= 0) return;
        boolean own = openBatch(ctx, x, y, w, h, w);
        for (int i = 0; i < w; i++) {
            int c = w == 1 ? left : mixArgb(left, right, i / (float) (w - 1));
            quad(ctx, x + i, y, x + i + 1, y + h, c, c);
        }
        if (own) batch = null;
    }

    public static void roundVeil(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int r,
                                 int hx0, int hy0, int hx1, int hy1, int argb) {
        if (w <= 0 || h <= 0) return;
        for (int dy = 0; dy < h; dy++) {
            int left = x + insetLeft(r, r, h, dy), right = x + w - insetRight(r, r, h, dy);
            if (right <= left) continue;
            int yy = y + dy;
            if (yy < hy0 || yy >= hy1 || hx1 <= hx0) {
                rect(ctx, left, yy, right - left, 1, argb);
                continue;
            }
            if (hx0 > left) rect(ctx, left, yy, hx0 - left, 1, argb);
            if (right > hx1) rect(ctx, hx1, yy, right - hx1, 1, argb);
        }
    }

    public static void roundOutline(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int r, int argb) {
        if (w <= 0 || h <= 0) return;
        int ri = Math.max(0, r - 1);
        for (int dy = 0; dy < h; dy++) {
            int i = 0;
            if (dy < r) i = Math.max(i, arcInset(r, dy));
            if (dy >= h - r) i = Math.max(i, arcInset(r, h - 1 - dy));
            int left = x + i, right = x + w - i;
            int dy2 = dy - 1, h2 = h - 2;
            if (dy2 < 0 || dy2 >= h2 || w <= 2) {
                rect(ctx, left, y + dy, right - left, 1, argb);
                continue;
            }
            int ii = 0;
            if (dy2 < ri) ii = Math.max(ii, arcInset(ri, dy2));
            if (dy2 >= h2 - ri) ii = Math.max(ii, arcInset(ri, h2 - 1 - dy2));
            int il = x + 1 + ii, ir = x + w - 1 - ii;
            if (il >= ir) { rect(ctx, left, y + dy, right - left, 1, argb); continue; }
            rect(ctx, left, y + dy, Math.max(0, il - left), 1, argb);
            rect(ctx, ir, y + dy, Math.max(0, right - ir), 1, argb);
        }
    }

    public static void card(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                            int tl, int tr, int br, int bl,
                            int fillTop, int fillBottom, int border) {
        roundRect(ctx, x, y, w, h, tl, tr, br, bl, border);
        roundRectGrad(ctx, x + 1, y + 1, w - 2, h - 2,
                Math.max(0, tl - 1), Math.max(0, tr - 1),
                Math.max(0, br - 1), Math.max(0, bl - 1), fillTop, fillBottom);
    }

    public static void card(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int r,
                            int fill, int border) {
        card(ctx, x, y, w, h, r, r, r, r, fill, fill, border);
    }

    public static void shadow(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int r) {
        shadow(ctx, x, y, w, h, r, 1);
    }

    public static void shadow(GuiGraphicsExtractor ctx, int x, int y, int w, int h, int r, int dx) {
        if (w <= 0 || h <= 0 || !com.xerocode.Settings.shadows()) return;
        int[] run = null;
        int from = y + 2;
        for (int row = y + 2; row <= y + h + 3; row++) {
            int[] now = row < y + h + 3 ? shadowRow(x, y, w, h, Math.max(0, r), dx, row) : null;
            if (run != null && java.util.Arrays.equals(run, now)) continue;
            if (run != null) {
                shadowRun(ctx, run, 0, from, row, Theme.SHADOW);
                shadowRun(ctx, run, 4, from, row, Theme.SHADOW_SOFT);
            }
            run = now;
            from = row;
        }
    }

    private static int[] shadowRow(int x, int y, int w, int h, int r, int dx, int row) {
        int[] body = span(x, y, w, h, r, row);
        int[] core = span(x + dx, y + 2, w, h, r, row);
        int[] soft = span(x + dx, y + 3, w, h, r, row);
        int[] covered = body[0] >= body[1] ? core : core[0] >= core[1] ? body
                : new int[]{Math.min(body[0], core[0]), Math.max(body[1], core[1])};
        int[] out = new int[8];
        cut(core, body, out, 0);
        cut(soft, covered, out, 4);
        return out;
    }

    private static int[] span(int x, int y, int w, int h, int r, int row) {
        if (row < y || row >= y + h) return new int[]{0, 0};
        int dy = row - y;
        return new int[]{x + insetLeft(r, r, h, dy), x + w - insetRight(r, r, h, dy)};
    }

    private static void cut(int[] a, int[] b, int[] out, int at) {
        if (a[0] >= a[1]) return;
        if (b[0] >= b[1] || b[1] <= a[0] || b[0] >= a[1]) {
            out[at] = a[0];
            out[at + 1] = a[1];
            return;
        }
        if (a[0] < b[0]) { out[at] = a[0]; out[at + 1] = b[0]; }
        if (b[1] < a[1]) { out[at + 2] = b[1]; out[at + 3] = a[1]; }
    }

    private static void shadowRun(GuiGraphicsExtractor ctx, int[] run, int at, int from, int to, int argb) {
        for (int k = at; k < at + 4; k += 2)
            if (run[k + 1] > run[k]) rect(ctx, run[k], from, run[k + 1] - run[k], to - from, argb);
    }

    public static void blockShape(GuiGraphicsExtractor ctx, int x, int y, int w, int h,
                                  int openFrom, int openTo,
                                  int fillTop, int fillBottom, int border) {
        if (w <= 0 || h <= 0) return;
        rect(ctx, x, y, w, h, border);
        int iw = w - 2, ih = h - 2;
        if (iw > 0 && ih > 0)
            quad(ctx, x + 1, y + 1, x + 1 + iw, y + 1 + ih, fillTop, fillBottom);
        if (openTo > openFrom)
            rect(ctx, openFrom, y + h - 1, openTo - openFrom, 1, fillBottom);
    }

    public static void span(GuiGraphicsExtractor ctx, int l, int r, int y, int hole0, int hole1, int argb) {
        rect(ctx, l, y, Math.max(0, Math.min(hole0, r) - l), 1, argb);
        int right = Math.max(l, hole1);
        rect(ctx, right, y, Math.max(0, r - right), 1, argb);
    }

    public static String fit(Font tr, String s, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (tr.width(s) <= maxWidth) return s;
        int room = maxWidth - tr.width("…");
        if (room <= 0) return "…";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (tr.width(sb.toString() + s.charAt(i)) > room) break;
            sb.append(s.charAt(i));
        }
        return sb + "…";
    }

    public static void textCenter(GuiGraphicsExtractor ctx, Font tr, String s, int x, int y,
                                  int w, int room, int rgb, boolean shadow) {
        String t = fit(tr, s, room);
        text(ctx, tr, t, x + (w - tr.width(t)) / 2, y, rgb, shadow);
    }

    public static void text(GuiGraphicsExtractor ctx, Font tr, String s, int x, int y,
                            int rgb, boolean shadow) {
        int argb = opaque(rgb);
        boolean smooth = SmoothText.draw(ctx, tr, s, x, y, argb, shadow);
        if (!smooth) ctx.text(tr, s, x, y, argb, shadow);
        Tape.text(smooth, s, x, y, argb, shadow);
    }

    public static void text(GuiGraphicsExtractor ctx, Font tr, FormattedCharSequence s, int x, int y,
                            int rgb, boolean shadow) {
        int argb = opaque(rgb);
        boolean smooth = SmoothText.draw(ctx, tr, s, x, y, argb, shadow);
        if (!smooth) ctx.text(tr, s, x, y, argb, shadow);
        Tape.text(smooth, s, x, y, argb, shadow);
    }

    public static void textScaled(GuiGraphicsExtractor ctx, Font tr, FormattedCharSequence s, int x, int y,
                                  int scale, int rgb, boolean shadow) {
        if (scale <= 1) { text(ctx, tr, s, x, y, rgb, shadow); return; }
        var m = ctx.pose();
        m.pushMatrix();
        m.translate(x, y);
        m.scale(scale, scale);
        Tape.scaled(x, y, scale);
        text(ctx, tr, s, 0, 0, rgb, shadow);
        Tape.unscaled();
        m.popMatrix();
    }

    public static void item(GuiGraphicsExtractor ctx, ItemStack stack, int x, int y, int size) {
        if (stack.isEmpty()) return;
        Tape.item(stack, x, y, size);
        if (size == 16) { Icons.draw(ctx, stack, x, y); return; }
        var m = ctx.pose();
        m.pushMatrix();
        m.translate(x, y);
        m.scale(size / 16f, size / 16f);
        Icons.draw(ctx, stack, 0, 0);
        m.popMatrix();
    }

    public static FormattedCharSequence ordered(String s) {
        return net.minecraft.locale.Language.getInstance()
                .getVisualOrder(net.minecraft.network.chat.FormattedText.of(s));
    }

    public static void textFit(GuiGraphicsExtractor ctx, Font tr, String s, int x, int y,
                               int maxWidth, int rgb, boolean shadow) {
        text(ctx, tr, fit(tr, s, maxWidth), x, y, rgb, shadow);
    }

    public static void textRight(GuiGraphicsExtractor ctx, Font tr, String s, int right, int y,
                                 int rgb, boolean shadow) {
        text(ctx, tr, s, right - tr.width(s), y, rgb, shadow);
    }

    public static int badge(GuiGraphicsExtractor ctx, Font tr, String s, int x, int y,
                            int fill, int rgb) {
        int w = tr.width(s) + 8;
        round(ctx, x, y, w, 11, 3, fill);
        ctx.text(tr, s, x + 4, y + 2, opaque(rgb), false);
        return w;
    }

    public static int badgeWidth(Font tr, String s) { return tr.width(s) + 8; }

    public static void glyph(GuiGraphicsExtractor ctx, String[] rows, int x, int y, int rgb) {
        cells(ctx, rows, x, y, '+', argb(0x80, rgb));
        cells(ctx, rows, x, y, '#', opaque(rgb));
    }

    private static void cells(GuiGraphicsExtractor ctx, String[] rows, int x, int y, char mark, int c) {
        for (int r = 0; r < rows.length; r++) {
            String row = rows[r];
            int run = 0;
            for (int i = 0; i <= row.length(); i++) {
                boolean on = i < row.length() && row.charAt(i) == mark;
                if (on) { run++; continue; }
                if (run > 0) { quad(ctx, x + i - run, y + r, x + i, y + r + 1, c, c); run = 0; }
            }
        }
    }

    public static int glyphW(String[] rows) { return rows[0].length(); }
    public static int glyphH(String[] rows) { return rows.length; }

    public static final String[] CHEVRON_LEFT = {
            "   #",
            "  ##",
            " ## ",
            "##  ",
            " ## ",
            "  ##",
            "   #"};
    public static final String[] HOME = {
            "    #    ",
            "   ###   ",
            "  #+ +#  ",
            " #+   +# ",
            "##     ##",
            " #     # ",
            " # +#+ # ",
            " # # # # ",
            " ### ### "};
    public static final String[] EQUAL = {
            "#####",
            "     ",
            "     ",
            "#####"};
    public static final String[] CARET_DOWN = {
            "#####",
            " ### ",
            "  #  "};
    public static final String[] CARET_UP = {
            "  #  ",
            " ### ",
            "#####"};
    public static final String[] CARET_RIGHT = {
            "#  ",
            "## ",
            "###",
            "## ",
            "#  "};
    public static final String[] PLUS = {
            "  #  ",
            "  #  ",
            "#####",
            "  #  ",
            "  #  "};
    public static final String[] MINUS = {
            "     ",
            "     ",
            "#####",
            "     ",
            "     "};
    public static final String[] CROSS = {
            "#    #",
            " #  # ",
            "  ##  ",
            "  ##  ",
            " #  # ",
            "#    #"};
    public static final String[] CHECK = {
            "     #",
            "    ##",
            "#  ## ",
            "####  ",
            " ##   "};
    public static final String[] STAR = {
            "    #    ",
            "   +#+   ",
            "   ###   ",
            "+#######+",
            " +#####+ ",
            "  #####  ",
            "  #####  ",
            " +##+##+ ",
            " #+   +# "};
    public static final String[] SHOP = {
            "    #    ",
            "  ## ##  ",
            "##     ##",
            "# ## ## #",
            "#   #   #",
            "#   #   #",
            "##  #  ##",
            "  ## ##  ",
            "    #    "};
    public static final String[] GRAB = {
            "    #    ",
            "    #    ",
            "    #    ",
            "  # # #  ",
            "  +###+  ",
            "   +#+   ",
            "         ",
            "#       #",
            "#########"};
    public static final String[] SEARCH = {
            " +###+   ",
            "+#   #+  ",
            "#     #  ",
            "#     #  ",
            "#     #  ",
            "+#   #+  ",
            " +###+#  ",
            "      ## ",
            "       ##"};
    public static final String[] TRASH = {
            "   ###   ",
            "#########",
            " #     # ",
            " # # # # ",
            " # # # # ",
            " # # # # ",
            " # # # # ",
            " #     # ",
            " +#####+ "};
    public static final String[] LOAD = {
            "    #    ",
            "    #    ",
            "    #    ",
            "  # # #  ",
            "  +###+  ",
            "   +#+   ",
            "#       #",
            "#       #",
            "+#######+"};
    public static final String[] UPLOAD = {
            "   +#+   ",
            "  +###+  ",
            "  # # #  ",
            "    #    ",
            "    #    ",
            "    #    ",
            "#       #",
            "#       #",
            "+#######+"};
    public static final String[] FIT = {
            "###   ###",
            "#       #",
            "#       #",
            "         ",
            "         ",
            "         ",
            "#       #",
            "#       #",
            "###   ###"};
    public static final String[] UNDO = {
            "   #     ",
            "  ##     ",
            " #######+",
            "  ##    #",
            "   #    #",
            "        #",
            "       +#",
            "  #####+ "};
    public static final String[] REDO = {
            "     #   ",
            "     ##  ",
            "+####### ",
            "#    ##  ",
            "#    #   ",
            "#        ",
            "#+       ",
            " +#####  "};
    public static final String[] WARN = {
            "   #   ",
            "  +#+  ",
            "  # #  ",
            " ## ## ",
            " ##### ",
            "### ###"};
    public static final String[] WINDOW = {
            "+#######+",
            "#########",
            "#       #",
            "# ###   #",
            "#       #",
            "# ##### #",
            "#       #",
            "+#######+"};
    public static final String[] RESET = {
            "  +###+ #",
            " #+   +##",
            "#+    ###",
            "#        ",
            "#       #",
            "#       #",
            "#+     +#",
            " #+   +# ",
            "  +###+  "};
    public static final String[] COPY = {
            "   +####+",
            "   #    #",
            "+####+  #",
            "#    #  #",
            "#    #  #",
            "#    #  #",
            "#    ##+ ",
            "#    #   ",
            "+####+   "};
    public static final String[] CUT = {
            "#       #",
            "+#     #+",
            " +#   #+ ",
            "  +# #+  ",
            "    #    ",
            "+##+ +##+",
            "#  # #  #",
            "#  # #  #",
            "+##+ +##+"};
    public static final String[] PLUG = {
            "  #   #  ",
            "  #   #  ",
            " ####### ",
            " #     # ",
            " #     # ",
            " +#   #+ ",
            "  +###+  ",
            "    #    ",
            "    #    "};
    public static final String[] USERS = {
            " +#+     ",
            " ### +#+ ",
            " +#+ ### ",
            "     +#+ ",
            "+###+ ++ ",
            "##### ##+",
            "##### ###",
            "##### ###"};
    public static final String[] SELECT = {
            "#        ",
            "##       ",
            "# #      ",
            "#  #     ",
            "#   #    ",
            "#    #   ",
            "#  ###   ",
            "## #     ",
            "#   #    "};
    public static final String[] MARQUEE = {
            "## ### ##",
            "#       #",
            "         ",
            "#       #",
            "#       #",
            "#       #",
            "         ",
            "#       #",
            "## ### ##"};
    public static final String[] PASTE = {
            "   +#+   ",
            "+## # ##+",
            "# +###+ #",
            "#       #",
            "# ##### #",
            "#       #",
            "# ###   #",
            "#       #",
            "+#######+"};
    public static final String[] WRAP = {
            "+#######+",
            "#        ",
            "#  ##### ",
            "#  ##### ",
            "#  ##### ",
            "#        ",
            "+#######+"};
    public static final String[] DUPLICATE = {
            "+####+   ",
            "#    #   ",
            "#    # # ",
            "#    # # ",
            "#    ####",
            "#    # # ",
            "#    # # ",
            "+####+   "};
    public static final String[] TARGET = {
            "    #    ",
            "  +###+  ",
            " +#   #+ ",
            " #     # ",
            "### # ###",
            " #     # ",
            " +#   #+ ",
            "  +###+  ",
            "    #    "};
    public static final String[] NOT = {
            "  +###+  ",
            " #+   ## ",
            "#+    #+#",
            "#    #  #",
            "#   #   #",
            "#  #    #",
            "#+#    +#",
            " ##   +# ",
            "  +###+  "};
    public static final String[] NAME = {
            "  +###+  ",
            "  # # #  ",
            "    #    ",
            "    #    ",
            "    #    ",
            "    #    ",
            "   ###   "};
    public static final String[] LINES = {
            "#######",
            "       ",
            "#######",
            "       ",
            "#####  "};
    public static final String[] TIDY = {
            "## ## ##",
            "## ## ##",
            "## ## ##",
            "## ## ##",
            "##    ##",
            "##    ##",
            "##      "};
    public static final String[] IMAGE = {
            "+#######+",
            "#       #",
            "#  ##   #",
            "#  ##   #",
            "#     # #",
            "#  # ####",
            "# #######",
            "+#######+"};
    public static final String[] LOCK = {
            "  +#+  ",
            " +# #+ ",
            " #   # ",
            " #   # ",
            "#######",
            "#######",
            "### ###",
            "#######",
            "+#####+"};
    public static final String[] PIN = {
            " +###+ ",
            "+#   #+",
            "#     #",
            "#  #  #",
            "#     #",
            "+#   #+",
            " +# #+ ",
            "  +#+  ",
            "   #   "};
    public static final String[] ARROW_RIGHT = {
            "   #   ",
            "    #  ",
            "     # ",
            "#######",
            "     # ",
            "    #  ",
            "   #   "};
    public static final String[] BRICKS = {
            "+#######+",
            "#   #   #",
            "#########",
            "# #   # #",
            "#########",
            "#   #   #",
            "+#######+"};
    public static final String[] PLAY = {
            "#      ",
            "###    ",
            "#####  ",
            "#######",
            "#####  ",
            "###    ",
            "#      "};
    public static final String[] PAUSE = {
            "##  ##",
            "##  ##",
            "##  ##",
            "##  ##",
            "##  ##",
            "##  ##",
            "##  ##"};
    public static final String[] REWIND = {
            "##    #",
            "##  ###",
            "## ####",
            "#######",
            "## ####",
            "##  ###",
            "##    #"};
    public static final String[] CURSOR = {
            "#      ",
            "##     ",
            "# #    ",
            "#  #   ",
            "#   #  ",
            "#    # ",
            "#  ### ",
            "# #    ",
            "##     "};
    public static final String[] GEAR = {
            "   ##    ",
            "#########",
            "   ##    ",
            "         ",
            "     ##  ",
            "#########",
            "     ##  "};
    public static final String[] SIDEBAR = {
            "+#######+",
            "####    #",
            "####    #",
            "####    #",
            "####    #",
            "####    #",
            "####    #",
            "+#######+"};
    public static final String[] CODE = {
            "      #    ",
            "  #   # #  ",
            " #   #   # ",
            "#    #    #",
            " #   #   # ",
            "  # #   #  ",
            "    #      "};
    public static final String[] CANVAS = {
            "+#####+  ",
            "#######  ",
            "         ",
            "+#######+",
            "#########",
            "         ",
            "+####+   ",
            "######   "};
    public static final String[] PACK = {
            "   ###   ",
            "  #   #  ",
            " +#####+ ",
            " #     # ",
            " # ### # ",
            " # # # # ",
            " # ### # ",
            " #     # ",
            " +#####+ "};
    public static final String[] KEYBOARD = {
            "+#######+",
            "#       #",
            "# # # # #",
            "#       #",
            "# ##### #",
            "#       #",
            "+#######+"};
    public static final String[] LOOP = {
            "     #   ",
            " +#####+ ",
            "+#   #  #",
            "#       #",
            "#  #   +#",
            " +#####+ ",
            "   #     "};
    public static final String[] SPEAKER = {
            "   +#  + ",
            "  +##   #",
            "####  # #",
            "####  # #",
            "####  # #",
            "  +##   #",
            "   +#  + "};
    public static final String[] SPEAKER_OFF = {
            "   +#    ",
            "  +##    ",
            "####  # #",
            "####   # ",
            "####  # #",
            "  +##    ",
            "   +#    "};

    private Draw() {}
}
