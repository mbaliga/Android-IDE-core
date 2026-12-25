// SPDX-License-Identifier: GPL-3.0-or-later
// A list model over an array of objects that each carry a key. A new array is compared with the old
// one, so a list keeps its place, its open rows and its animations when one thing in it changes.
#pragma once

#include <QAbstractListModel>
#include <QVariant>

class KeyedModel : public QAbstractListModel {
    Q_OBJECT
    Q_PROPERTY(QVariant source READ source WRITE setSource NOTIFY sourceChanged)
    Q_PROPERTY(QString key READ key WRITE setKey NOTIFY keyChanged)
    Q_PROPERTY(int count READ count NOTIFY sourceChanged)

public:
    explicit KeyedModel(QObject *parent = nullptr) : QAbstractListModel(parent) {}

    QVariant source() const { return m_rows; }
    QString key() const { return m_key; }
    int count() const { return m_rows.size(); }
    void setSource(const QVariant &source);
    void setKey(const QString &key);
    Q_INVOKABLE QVariant at(int row) const { return row >= 0 && row < m_rows.size() ? m_rows.at(row) : QVariant(); }
    Q_INVOKABLE int find(const QString &key) const;

    int rowCount(const QModelIndex &parent = {}) const override { return parent.isValid() ? 0 : m_rows.size(); }
    QVariant data(const QModelIndex &index, int role) const override;
    QHash<int, QByteArray> roleNames() const override { return {{Qt::UserRole, "row"}}; }

signals:
    void sourceChanged();
    void keyChanged();

private:
    QString keyOf(const QVariant &row) const { return row.toMap().value(m_key).toString(); }
    QVariantList m_rows;
    QString m_key = QStringLiteral("id");
};
