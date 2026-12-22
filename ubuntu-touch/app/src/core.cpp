// SPDX-License-Identifier: GPL-3.0-or-later
#include "core.h"

#include <QJSEngine>
#include <QJsonArray>
#include <QJsonDocument>
#include <QQmlEngine>

Core::Core(QObject *parent) : QObject(parent) {
    m_process.setProcessChannelMode(QProcess::ForwardedErrorChannel);
    connect(&m_process, &QProcess::readyReadStandardOutput, this, &Core::read);
    connect(&m_process, QOverload<int, QProcess::ExitStatus>::of(&QProcess::finished), this, [this] { ended(); });
    connect(&m_process, &QProcess::errorOccurred, this, [this](QProcess::ProcessError e) {
        if (e == QProcess::FailedToStart) setFailure(tr("Fonebrew's core could not start."));
    });
}

Core::~Core() {
    // Closing its input is how the core is asked to finish writing and go.
    m_closing = true;
    if (m_process.state() != QProcess::NotRunning) {
        m_process.closeWriteChannel();
        if (!m_process.waitForFinished(4000)) m_process.kill();
        m_process.waitForFinished(1000);
    }
}

void Core::start(const QString &program, const QStringList &arguments) {
    m_program = program;
    m_arguments = arguments;
    m_process.start(program, arguments);
}

void Core::restart() {
    setFailure({});
    if (m_process.state() == QProcess::NotRunning) m_process.start(m_program, m_arguments);
}

QString Core::keyOf(const QString &topic, const QVariantMap &args) {
    if (args.isEmpty()) return topic;
    return topic + QLatin1Char('?') + QString::fromUtf8(QJsonDocument(QJsonObject::fromVariantMap(args)).toJson(QJsonDocument::Compact));
}

void Core::call(const QString &op, const QVariantMap &args, const QJSValue &then, const QJSValue &fail) {
    const QString id = QString::number(m_next++);
    m_pending.insert(id, {then, fail});
    write({{QStringLiteral("id"), id}, {QStringLiteral("op"), op}, {QStringLiteral("args"), QJsonObject::fromVariantMap(args)}});
}

void Core::watch(const QString &topic, const QVariantMap &args) {
    const QString key = keyOf(topic, args);
    Watched &w = m_watched[key];
    w.topic = topic;
    w.args = args;
    ++w.count;
    // Asked again even when it is watched already: a screen that has just opened needs the state now.
    write({{QStringLiteral("op"), QStringLiteral("watch")}, {QStringLiteral("key"), key}, {QStringLiteral("topic"), topic},
           {QStringLiteral("args"), QJsonObject::fromVariantMap(args)}});
}

void Core::unwatch(const QString &topic, const QVariantMap &args) {
    const QString key = keyOf(topic, args);
    auto it = m_watched.find(key);
    if (it == m_watched.end() || --it->count > 0) return;
    m_watched.erase(it);
    write({{QStringLiteral("op"), QStringLiteral("unwatch")}, {QStringLiteral("key"), key}});
}

void Core::write(const QJsonObject &message) {
    if (!m_ready) {
        m_waiting.append(message);
        return;
    }
    m_process.write(QJsonDocument(message).toJson(QJsonDocument::Compact) + '\n');
}

void Core::read() {
    m_buffer += m_process.readAllStandardOutput();
    int from = 0;
    for (int end = m_buffer.indexOf('\n', from); end >= 0; end = m_buffer.indexOf('\n', from)) {
        take(m_buffer.mid(from, end - from));
        from = end + 1;
    }
    m_buffer.remove(0, from);
}

void Core::take(const QByteArray &line) {
    const QJsonObject o = QJsonDocument::fromJson(line).object();
    if (o.isEmpty()) return;
    if (o.contains(QLatin1String("hello"))) {
        m_version = o.value(QLatin1String("version")).toString();
        m_ready = true;
        m_restarts = 0;
        setFailure({});
        const auto waiting = m_waiting;
        m_waiting.clear();
        for (const QJsonObject &w : waiting) write(w);
        emit readyChanged();
        return;
    }
    const QString key = o.value(QLatin1String("key")).toString();
    if (!key.isEmpty()) {
        if (o.contains(QLatin1String("piece"))) emit said(key, o.value(QLatin1String("piece")).toVariant());
        else emit state(key, o.value(QLatin1String("state")).toVariant());
        return;
    }
    const QString id = o.value(QLatin1String("id")).toString();
    const Pending p = m_pending.take(id);
    if (o.value(QLatin1String("ok")).toBool()) {
        if (p.then.isCallable()) {
            QJSValue then = p.then;
            QJSEngine *engine = qjsEngine(this);
            QJSValue r = then.call({engine ? engine->toScriptValue(o.value(QLatin1String("result")).toVariant()) : QJSValue()});
            if (r.isError()) qWarning("%s", qPrintable(r.toString()));
        }
    } else {
        const QString sentence = o.value(QLatin1String("say")).toString();
        if (p.fail.isCallable()) {
            QJSValue fail = p.fail;
            fail.call({QJSValue(sentence), QJSValue(o.value(QLatin1String("code")).toString())});
        } else if (!sentence.isEmpty()) {
            emit trouble(sentence);
        }
    }
}

void Core::ended() {
    if (m_closing) return;
    m_ready = false;
    m_buffer.clear();
    m_pending.clear();
    m_waiting.clear();
    // What was on screen is asked for again when the core is back. Everything it knows is on disk.
    for (auto it = m_watched.constBegin(); it != m_watched.constEnd(); ++it) {
        m_waiting.append({{QStringLiteral("op"), QStringLiteral("watch")}, {QStringLiteral("key"), it.key()},
                          {QStringLiteral("topic"), it->topic}, {QStringLiteral("args"), QJsonObject::fromVariantMap(it->args)}});
    }
    emit readyChanged();
    if (m_restarts++ < 1) m_process.start(m_program, m_arguments);
    else setFailure(tr("Fonebrew's core stopped twice in a row. What you wrote is kept."));
}

void Core::setFailure(const QString &sentence) {
    if (m_failure == sentence) return;
    m_failure = sentence;
    emit failureChanged();
}

Core *Topic::s_core = nullptr;

Topic::Topic(QObject *parent) : QObject(parent) {
    if (!s_core) return;
    connect(s_core, &Core::state, this, [this](const QString &key, const QVariant &value) {
        if (key != m_key || !m_active) return;
        m_value = value;
        m_known = true;
        emit valueChanged();
    });
    connect(s_core, &Core::said, this, [this](const QString &key, const QVariant &piece) {
        if (key == m_key && m_active) emit said(piece);
    });
}

Topic::~Topic() { detach(); }

void Topic::attach() {
    if (!s_core || !m_active || m_name.isEmpty()) return;
    m_key = Core::keyOf(m_name, m_args);
    s_core->watch(m_name, m_args);
}

void Topic::detach() {
    if (!s_core || m_key.isEmpty()) return;
    s_core->unwatch(m_name, m_args);
    m_key.clear();
}

void Topic::setName(const QString &name) {
    if (m_name == name) return;
    detach();
    m_name = name;
    attach();
    emit nameChanged();
}

void Topic::setArgs(const QVariantMap &args) {
    if (m_args == args) return;
    detach();
    m_args = args;
    m_known = false;
    attach();
    emit argsChanged();
}

void Topic::setActive(bool active) {
    if (m_active == active) return;
    if (!active) detach();
    m_active = active;
    if (active) attach();
    emit activeChanged();
}
