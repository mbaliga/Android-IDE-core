// SPDX-License-Identifier: GPL-3.0-or-later
// The two things Hyle draws that QML has no element for: a cell with four corners of its own, and a
// line icon from its path. Paths and radii are the ones Hyle's Compose kit uses.
#pragma once

#include <QColor>
#include <QPainterPath>
#include <QQuickPaintedItem>

class Cell : public QQuickPaintedItem {
    Q_OBJECT
    Q_PROPERTY(QColor color MEMBER m_color WRITE setColor NOTIFY changed)
    // Corners as percentages of the shorter side: top left, top right, bottom right, bottom left.
    Q_PROPERTY(QVariantList corners MEMBER m_corners WRITE setCorners NOTIFY changed)

public:
    explicit Cell(QQuickItem *parent = nullptr);
    void paint(QPainter *painter) override;
    void setColor(const QColor &c) { m_color = c; update(); emit changed(); }
    void setCorners(const QVariantList &c) { m_corners = c; update(); emit changed(); }

signals:
    void changed();

private:
    QColor m_color = Qt::black;
    QVariantList m_corners{50, 50, 50, 50};
};

class Glyph : public QQuickPaintedItem {
    Q_OBJECT
    Q_PROPERTY(QString path MEMBER m_path WRITE setPath NOTIFY changed)
    Q_PROPERTY(QColor color MEMBER m_color WRITE setColor NOTIFY changed)
    Q_PROPERTY(qreal weight MEMBER m_weight WRITE setWeight NOTIFY changed)
    Q_PROPERTY(bool solid MEMBER m_solid WRITE setSolid NOTIFY changed)

public:
    explicit Glyph(QQuickItem *parent = nullptr);
    void paint(QPainter *painter) override;
    void setPath(const QString &p);
    void setColor(const QColor &c) { m_color = c; update(); emit changed(); }
    void setWeight(qreal w) { m_weight = w; update(); emit changed(); }
    void setSolid(bool s) { m_solid = s; update(); emit changed(); }

    static QPainterPath parse(const QString &svg);

signals:
    void changed();

private:
    QString m_path;
    QPainterPath m_drawn;
    QColor m_color = Qt::white;
    qreal m_weight = 1.6;
    bool m_solid = false;
};
