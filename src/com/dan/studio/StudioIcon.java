package com.dan.studio;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.GeneralPath;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;

import com.dan.ficons.FIcon;
import com.dan.ficons.FIconPaint;

/** Die Symbole der Werkzeugleiste und der Ebenenliste, gemalt im Stil der F-Komponenten. */
enum StudioIcon implements FIcon {

    OPEN {
        @Override
        void draw(Graphics2D g, float d) {
            Path2D back = path(d, .12, .78, .12, .24, .40, .24, .48, .34, .82, .34, .82, .46, .28, .46);
            body(g, back, d);
            body(g, path(d, .14, .80, .30, .46, .94, .46, .78, .80), d);
        }
    },
    PROJECT {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, round(d, .16, .16, .68, .68, .12), d);
            g.setColor(FIconPaint.INK);
            g.fill(new Rectangle2D.Float(d * .32f, d * .16f, d * .36f, d * .22f));
            g.setColor(FIconPaint.DARK_HOLE);
            g.fill(round(d, .28, .52, .44, .24, .05));
        }
    },
    PICTURE {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, round(d, .10, .20, .80, .60, .12), d);
            g.setColor(FIconPaint.INK);
            g.fill(path(d, .18, .72, .40, .42, .54, .60, .64, .50, .82, .72));
            g.fill(new Ellipse2D.Float(d * .62f, d * .28f, d * .13f, d * .13f));
        }
    },
    FIT {
        @Override
        void draw(Graphics2D g, float d) {
            g.setPaint(FIconPaint.liquid(0, 0, d, d));
            g.setStroke(stroke(d, .10));
            for (int i = 0; i < 4; i++) {
                AffineTransform t = AffineTransform.getRotateInstance(i * Math.PI / 2, d / 2, d / 2);
                g.draw(t.createTransformedShape(open(d, .16, .36, .16, .16, .36, .16)));
            }
            body(g, path(d, .28, .68, .46, .36, .56, .52, .62, .44, .74, .68), d);
        }
    },
    TOP {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, round(d, .18, .18, .64, .64, .08), d);
            g.setColor(FIconPaint.INK);
            g.setStroke(stroke(d, .06));
            g.draw(new Ellipse2D.Float(d * .30f, d * .32f, d * .40f, d * .36f));
            g.draw(new Ellipse2D.Float(d * .41f, d * .42f, d * .18f, d * .16f));
        }
    },
    OBLIQUE {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, path(d, .06, .66, .32, .44, .94, .52, .70, .80), d);
            body(g, path(d, .24, .62, .46, .18, .58, .40, .64, .32, .80, .62, .52, .68), d);
        }
    },
    MAP {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, path(d, .10, .24, .36, .14, .64, .24, .90, .14, .90, .76, .64, .86, .36, .76, .10, .86), d);
            g.setColor(FIconPaint.INK);
            g.setStroke(stroke(d, .05));
            g.draw(open(d, .36, .18, .36, .74));
            g.draw(open(d, .64, .26, .64, .82));
        }
    },
    BOTH {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, round(d, .08, .18, .38, .64, .08), d);
            body(g, round(d, .54, .18, .38, .64, .08), d);
            g.setColor(FIconPaint.INK);
            g.setStroke(stroke(d, .05));
            g.draw(open(d, .20, .22, .20, .78));
            g.draw(open(d, .34, .22, .34, .78));
            g.fill(path(d, .60, .70, .72, .40, .78, .54, .82, .48, .87, .70));
        }
    },
    SLOPE {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, path(d, .08, .82, .92, .82, .92, .20), d);
            g.setColor(FIconPaint.INK);
            g.setStroke(stroke(d, .06));
            g.draw(new Arc2D.Float(d * -.18f, d * .56f, d * .52f, d * .52f, 0, 37, Arc2D.OPEN));
            g.draw(open(d, .52, .70, .78, .70, .78, .50));
        }
    },
    CONTOURS {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, blob(d, .42, .50, 1), d);
            g.setColor(FIconPaint.INK);
            g.setStroke(stroke(d, .055));
            g.draw(blob(d, .44, .50, .68));
            g.draw(blob(d, .46, .49, .36));
        }
    },
    HISTOGRAM {
        @Override
        void draw(Graphics2D g, float d) {
            double[] tops = {.62, .34, .14, .42, .70};
            for (int i = 0; i < tops.length; i++) {
                body(g, round(d, .09 + .168 * i, tops[i], .135, .88 - tops[i], .03), d);
            }
        }
    },
    COORDINATES {
        @Override
        void draw(Graphics2D g, float d) {
            GeneralPath pin = new GeneralPath();
            pin.moveTo(d * .50f, d * .92f);
            pin.curveTo(d * .30f, d * .62f, d * .20f, d * .52f, d * .20f, d * .36f);
            pin.curveTo(d * .20f, d * .18f, d * .34f, d * .08f, d * .50f, d * .08f);
            pin.curveTo(d * .66f, d * .08f, d * .80f, d * .18f, d * .80f, d * .36f);
            pin.curveTo(d * .80f, d * .52f, d * .70f, d * .62f, d * .50f, d * .92f);
            pin.closePath();
            body(g, pin, d);
            g.setColor(FIconPaint.INK);
            g.fill(new Ellipse2D.Float(d * .38f, d * .24f, d * .24f, d * .24f));
        }
    },
    INFO {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, new Ellipse2D.Float(d * .12f, d * .12f, d * .76f, d * .76f), d);
            g.setColor(FIconPaint.INK);
            g.fill(new Ellipse2D.Float(d * .435f, d * .25f, d * .13f, d * .13f));
            g.fill(round(d, .44, .44, .12, .32, .06));
        }
    },
    COMMANDS {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, round(d, .08, .24, .84, .52, .14), d);
            g.setColor(FIconPaint.INK);
            g.setStroke(stroke(d, .08));
            g.draw(open(d, .22, .38, .34, .50, .22, .62));
            g.draw(open(d, .46, .62, .68, .62));
        }
    },
    UP {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, path(d, .50, .16, .86, .56, .64, .56, .64, .84, .36, .84, .36, .56, .14, .56), d);
        }
    },
    DOWN {
        @Override
        void draw(Graphics2D g, float d) {
            body(g, path(d, .50, .84, .86, .44, .64, .44, .64, .16, .36, .16, .36, .44, .14, .44), d);
        }
    },
    REMOVE {
        @Override
        void draw(Graphics2D g, float d) {
            Area bin = new Area(path(d, .24, .34, .76, .34, .70, .88, .30, .88));
            bin.add(new Area(round(d, .16, .22, .68, .10, .05)));
            bin.add(new Area(round(d, .38, .12, .24, .12, .05)));
            body(g, bin, d);
            g.setColor(FIconPaint.INK);
            g.setStroke(stroke(d, .06));
            g.draw(open(d, .42, .46, .44, .76));
            g.draw(open(d, .58, .46, .56, .76));
        }
    };

    abstract void draw(Graphics2D g, float d);

    @Override
    public void paintGlyph(Graphics2D g2, int dim) {
        FIconPaint.hints(g2);
        draw(g2, dim);
    }

    /** Füllung, Glanz und Glasrand. */
    private static void body(Graphics2D g, Shape s, float d) {
        Rectangle2D b = s.getBounds2D();
        float x = (float) b.getX();
        float y = (float) b.getY();
        float w = (float) b.getWidth();
        float h = (float) b.getHeight();
        g.setPaint(FIconPaint.liquid(x, y, w, h));
        g.fill(s);
        Shape clip = g.getClip();
        g.clip(s);
        FIconPaint.shine(g, x, y, w, h);
        g.setClip(clip);
        FIconPaint.rim(g, s, d * .04f);
    }

    /** Ein unregelmäßiger Ring, wie ihn eine Höhenlinie um einen Berg zieht. */
    private static Shape blob(float d, double x, double y, double size) {
        Path2D s = new Path2D.Double();
        for (int i = 0; i < 48; i++) {
            double a = i * Math.PI / 24;
            double r = size * (.37 + .05 * Math.cos(2 * a + .6) + .035 * Math.sin(3 * a));
            double px = d * (x + .04 + r * 1.12 * Math.cos(a));
            double py = d * (y + r * .92 * Math.sin(a));
            if (i == 0) {
                s.moveTo(px, py);
            } else {
                s.lineTo(px, py);
            }
        }
        s.closePath();
        return s;
    }

    private static BasicStroke stroke(float d, double w) {
        return new BasicStroke(Math.max(1f, (float) (d * w)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    private static Shape round(float d, double x, double y, double w, double h, double r) {
        return new RoundRectangle2D.Double(d * x, d * y, d * w, d * h, d * r * 2, d * r * 2);
    }

    private static Path2D open(float d, double... p) {
        Path2D s = new Path2D.Double();
        s.moveTo(d * p[0], d * p[1]);
        for (int i = 2; i < p.length; i += 2) {
            s.lineTo(d * p[i], d * p[i + 1]);
        }
        return s;
    }

    private static Path2D path(float d, double... p) {
        Path2D s = open(d, p);
        s.closePath();
        return s;
    }
}
