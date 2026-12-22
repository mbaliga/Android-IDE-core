// SPDX-License-Identifier: GPL-3.0-or-later
#include "shapes.h"

#include <QPainter>
#include <QtMath>

Cell::Cell(QQuickItem *parent) : QQuickPaintedItem(parent) { setAntialiasing(true); }

void Cell::paint(QPainter *p) {
    const qreal w = width(), h = height(), side = qMin(w, h);
    auto corner = [&](int i) { return (i < m_corners.size() ? m_corners.at(i).toReal() : 50.0) / 100.0 * side; };
    qreal tl = corner(0), tr = corner(1), br = corner(2), bl = corner(3);
    // Two corners that together ask for more than their edge share it out.
    const qreal k = qMin(1.0, qMin(qMin(w / qMax(1.0, tl + tr), w / qMax(1.0, bl + br)), qMin(h / qMax(1.0, tl + bl), h / qMax(1.0, tr + br))));
    tl *= k; tr *= k; br *= k; bl *= k;
    QPainterPath path;
    path.moveTo(tl, 0);
    path.lineTo(w - tr, 0);
    path.arcTo(w - 2 * tr, 0, 2 * tr, 2 * tr, 90, -90);
    path.lineTo(w, h - br);
    path.arcTo(w - 2 * br, h - 2 * br, 2 * br, 2 * br, 0, -90);
    path.lineTo(bl, h);
    path.arcTo(0, h - 2 * bl, 2 * bl, 2 * bl, 270, -90);
    path.lineTo(0, tl);
    path.arcTo(0, 0, 2 * tl, 2 * tl, 180, -90);
    path.closeSubpath();
    p->setRenderHint(QPainter::Antialiasing);
    p->fillPath(path, m_color);
}

Glyph::Glyph(QQuickItem *parent) : QQuickPaintedItem(parent) { setAntialiasing(true); }

void Glyph::setPath(const QString &p) {
    if (p == m_path) return;
    m_path = p;
    m_drawn = parse(p);
    update();
    emit changed();
}

void Glyph::paint(QPainter *p) {
    p->setRenderHint(QPainter::Antialiasing);
    const qreal k = qMin(width(), height()) / 24.0;
    p->scale(k, k);
    if (m_solid) p->fillPath(m_drawn, m_color);
    p->strokePath(m_drawn, QPen(m_color, m_weight, Qt::SolidLine, Qt::RoundCap, Qt::RoundJoin));
}

namespace {
// An SVG arc as Bézier curves (SVG 1.1, appendix F.6).
void arc(QPainterPath &path, QPointF from, qreal rx, qreal ry, qreal rotation, bool large, bool sweep, QPointF to) {
    if (from == to) return;
    if (rx == 0 || ry == 0) { path.lineTo(to); return; }
    rx = qAbs(rx); ry = qAbs(ry);
    const qreal phi = qDegreesToRadians(rotation), c = qCos(phi), s = qSin(phi);
    const QPointF d = (from - to) / 2;
    const qreal x = c * d.x() + s * d.y(), y = -s * d.x() + c * d.y();
    const qreal over = x * x / (rx * rx) + y * y / (ry * ry);
    if (over > 1) { rx *= qSqrt(over); ry *= qSqrt(over); }
    const qreal den = rx * rx * y * y + ry * ry * x * x;
    qreal co = qSqrt(qMax(0.0, (rx * rx * ry * ry - den) / den));
    if (large == sweep) co = -co;
    const qreal cxp = co * rx * y / ry, cyp = -co * ry * x / rx;
    const QPointF centre(c * cxp - s * cyp + (from.x() + to.x()) / 2, s * cxp + c * cyp + (from.y() + to.y()) / 2);
    const qreal a1 = qAtan2((y - cyp) / ry, (x - cxp) / rx);
    qreal da = qAtan2((-y - cyp) / ry, (-x - cxp) / rx) - a1;
    if (sweep && da < 0) da += 2 * M_PI;
    if (!sweep && da > 0) da -= 2 * M_PI;
    const int n = qMax(1, qCeil(qAbs(da) / (M_PI / 2)));
    const qreal step = da / n, t = 4.0 / 3.0 * qTan(step / 4);
    auto place = [&](qreal u, qreal v) { return QPointF(centre.x() + c * rx * u - s * ry * v, centre.y() + s * rx * u + c * ry * v); };
    for (int i = 0; i < n; ++i) {
        const qreal a = a1 + i * step, b = a + step;
        path.cubicTo(place(qCos(a) - t * qSin(a), qSin(a) + t * qCos(a)), place(qCos(b) + t * qSin(b), qSin(b) - t * qCos(b)),
                     i == n - 1 ? to : place(qCos(b), qSin(b)));
    }
}
}  // namespace

QPainterPath Glyph::parse(const QString &svg) {
    QPainterPath path;
    int i = 0;
    const int n = svg.size();
    auto gap = [&] { while (i < n && (svg[i].isSpace() || svg[i] == QLatin1Char(','))) ++i; };
    auto more = [&] { gap(); return i < n && (svg[i].isDigit() || svg[i] == QLatin1Char('-') || svg[i] == QLatin1Char('.') || svg[i] == QLatin1Char('+')); };
    auto number = [&]() -> qreal {
        gap();
        const int from = i;
        bool dot = false;
        if (i < n && (svg[i] == QLatin1Char('-') || svg[i] == QLatin1Char('+'))) ++i;
        while (i < n && (svg[i].isDigit() || (svg[i] == QLatin1Char('.') && !dot))) { dot = dot || svg[i] == QLatin1Char('.'); ++i; }
        return svg.mid(from, i - from).toDouble();
    };
    auto flag = [&] { gap(); return i < n && svg[i++] == QLatin1Char('1'); };
    QPointF at, first;
    QChar cmd;
    while (true) {
        gap();
        if (i >= n) break;
        if (svg[i].isLetter()) cmd = svg[i++];
        else if (!more()) break;
        const bool rel = cmd.isLower();
        const QPointF o = rel ? at : QPointF();
        switch (cmd.toUpper().toLatin1()) {
        case 'M': { const qreal x = number(), y = number(); at = first = o + QPointF(x, y); path.moveTo(at); cmd = rel ? QLatin1Char('l') : QLatin1Char('L'); break; }
        case 'L': { const qreal x = number(), y = number(); at = o + QPointF(x, y); path.lineTo(at); break; }
        case 'H': at.setX(o.x() + number()); path.lineTo(at); break;
        case 'V': at.setY(o.y() + number()); path.lineTo(at); break;
        case 'C': {
            const qreal a = number(), b = number(), c = number(), d = number(), x = number(), y = number();
            path.cubicTo(o + QPointF(a, b), o + QPointF(c, d), o + QPointF(x, y));
            at = o + QPointF(x, y);
            break;
        }
        case 'S': {
            // The only smooth curves in the set follow a curve, so the mirrored handle is always there.
            const QPointF h = path.elementCount() >= 3 ? QPointF(path.elementAt(path.elementCount() - 2)) : at;
            const qreal c = number(), d = number(), x = number(), y = number();
            path.cubicTo(2 * at - h, o + QPointF(c, d), o + QPointF(x, y));
            at = o + QPointF(x, y);
            break;
        }
        case 'A': {
            const qreal rx = number(), ry = number(), r = number();
            const bool large = flag(), sweep = flag();
            const qreal x = number(), y = number();
            const QPointF to = o + QPointF(x, y);
            arc(path, at, rx, ry, r, large, sweep, to);
            at = to;
            break;
        }
        case 'Z': path.closeSubpath(); at = first; path.moveTo(at); break;
        default: return path;
        }
    }
    return path;
}
