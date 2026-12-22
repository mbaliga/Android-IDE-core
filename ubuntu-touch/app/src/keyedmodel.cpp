// SPDX-License-Identifier: GPL-3.0-or-later
#include "keyedmodel.h"

#include <QJSValue>
#include <QSet>

QVariant KeyedModel::data(const QModelIndex &index, int role) const {
    if (role != Qt::UserRole || index.row() < 0 || index.row() >= m_rows.size()) return {};
    return m_rows.at(index.row());
}

int KeyedModel::find(const QString &key) const {
    for (int i = 0; i < m_rows.size(); ++i)
        if (keyOf(m_rows.at(i)) == key) return i;
    return -1;
}

void KeyedModel::setKey(const QString &key) {
    if (m_key == key) return;
    m_key = key;
    emit keyChanged();
}

void KeyedModel::setSource(const QVariant &source) {
    const QVariant plain = source.userType() == qMetaTypeId<QJSValue>() ? source.value<QJSValue>().toVariant() : source;
    const QVariantList next = plain.toList();

    QSet<QString> staying;
    for (const QVariant &row : next) staying.insert(keyOf(row));
    for (int i = m_rows.size() - 1; i >= 0; --i) {
        if (staying.contains(keyOf(m_rows.at(i)))) continue;
        beginRemoveRows({}, i, i);
        m_rows.removeAt(i);
        endRemoveRows();
    }
    for (int i = 0; i < next.size(); ++i) {
        const QString key = keyOf(next.at(i));
        int at = -1;
        for (int j = i; j < m_rows.size(); ++j) {
            if (keyOf(m_rows.at(j)) == key) { at = j; break; }
        }
        if (at < 0) {
            beginInsertRows({}, i, i);
            m_rows.insert(i, next.at(i));
            endInsertRows();
            continue;
        }
        if (at != i) {
            beginMoveRows({}, at, at, {}, i);
            m_rows.move(at, i);
            endMoveRows();
        }
        if (m_rows.at(i) != next.at(i)) {
            m_rows[i] = next.at(i);
            emit dataChanged(index(i), index(i));
        }
    }
    // Two rows with one key leave the old list longer than the new one.
    if (m_rows.size() > next.size()) {
        beginRemoveRows({}, next.size(), m_rows.size() - 1);
        m_rows = m_rows.mid(0, next.size());
        endRemoveRows();
    }
    emit sourceChanged();
}
