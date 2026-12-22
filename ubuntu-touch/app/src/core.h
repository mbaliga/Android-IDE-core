// SPDX-License-Identifier: GPL-3.0-or-later
// The link to Fonebrew's core: starts it as a child process and speaks one JSON message per line
// (ubuntu-touch/PROTOCOL.md). QML sees topics (state the core keeps us told about) and calls.
#pragma once

#include <QHash>
#include <QJSValue>
#include <QJsonObject>
#include <QObject>
#include <QProcess>
#include <QStringList>
#include <QTimer>
#include <QVariant>

class Core : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool ready READ ready NOTIFY readyChanged)
    Q_PROPERTY(QString failure READ failure NOTIFY failureChanged)
    Q_PROPERTY(QString version READ version NOTIFY readyChanged)

public:
    explicit Core(QObject *parent = nullptr);
    ~Core() override;

    bool ready() const { return m_ready; }
    QString failure() const { return m_failure; }
    QString version() const { return m_version; }

    void start(const QString &program, const QStringList &arguments);

    // Ask the core to do something. `then(result)` and `fail(sentence)` are optional.
    Q_INVOKABLE void call(const QString &op, const QVariantMap &args = {}, const QJSValue &then = {},
                          const QJSValue &fail = {});
    Q_INVOKABLE void restart();

    // Topics are counted: the core only works out what some screen is showing.
    void watch(const QString &topic, const QVariantMap &args);
    void unwatch(const QString &topic, const QVariantMap &args);
    static QString keyOf(const QString &topic, const QVariantMap &args);

signals:
    void readyChanged();
    void failureChanged();
    void state(const QString &key, const QVariant &value);
    void said(const QString &key, const QVariant &piece);
    // A sentence for the person when a call failed and its caller did not take the failure itself.
    void trouble(const QString &sentence);

private:
    struct Pending { QJSValue then, fail; };
    struct Watched { QString topic; QVariantMap args; int count = 0; };

    void write(const QJsonObject &message);
    void read();
    void take(const QByteArray &line);
    void ended();
    void setFailure(const QString &sentence);

    QProcess m_process;
    QString m_program;
    QStringList m_arguments;
    QByteArray m_buffer;
    QHash<QString, Pending> m_pending;
    QHash<QString, Watched> m_watched;
    QList<QJsonObject> m_waiting;
    quint64 m_next = 1;
    bool m_ready = false;
    bool m_closing = false;
    int m_restarts = 0;
    QString m_failure;
    QString m_version;
};

// One topic, as a QML element: Topic { name: "chat"; onValueChanged: … }
class Topic : public QObject {
    Q_OBJECT
    Q_PROPERTY(QString name READ name WRITE setName NOTIFY nameChanged)
    Q_PROPERTY(QVariantMap args READ args WRITE setArgs NOTIFY argsChanged)
    Q_PROPERTY(bool active READ active WRITE setActive NOTIFY activeChanged)
    Q_PROPERTY(QVariant value READ value NOTIFY valueChanged)
    Q_PROPERTY(bool known READ known NOTIFY valueChanged)

public:
    explicit Topic(QObject *parent = nullptr);
    ~Topic() override;

    QString name() const { return m_name; }
    QVariantMap args() const { return m_args; }
    bool active() const { return m_active; }
    QVariant value() const { return m_value; }
    bool known() const { return m_known; }
    void setName(const QString &name);
    void setArgs(const QVariantMap &args);
    void setActive(bool active);

    static void setCore(Core *core) { s_core = core; }

signals:
    void nameChanged();
    void argsChanged();
    void activeChanged();
    void valueChanged();
    void said(const QVariant &piece);

private:
    void attach();
    void detach();
    static Core *s_core;
    QString m_name;
    QVariantMap m_args;
    QString m_key;
    QVariant m_value;
    bool m_active = true;
    bool m_known = false;
};
