// SPDX-License-Identifier: GPL-3.0-or-later
#include <QClipboard>
#include <QCoreApplication>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QFontDatabase>
#include <QGuiApplication>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQuickWindow>
#include <QStandardPaths>

#include <algorithm>

#ifdef FONEBREW_LOOK
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QQmlExpression>
#include <functional>
#endif

#include "core.h"
#include "keyedmodel.h"
#include "shapes.h"

// The few things QML can't do for itself.
class Phone : public QObject {
    Q_OBJECT
    Q_PROPERTY(qreal unit READ unit CONSTANT)
    Q_PROPERTY(QString mono READ mono CONSTANT)
    Q_PROPERTY(bool lomiri READ lomiri CONSTANT)

public:
    // Ubuntu Touch tells apps how many pixels one grid unit takes; a unit is 8 dp.
    qreal unit() const {
        const qreal gu = qEnvironmentVariableIntValue("GRID_UNIT_PX");
        return gu > 0 ? gu / 8.0 / qApp->devicePixelRatio() : 1.0;
    }
    QString mono() const { return QFontDatabase::systemFont(QFontDatabase::FixedFont).family(); }
    bool lomiri() const { return qEnvironmentVariableIsSet("GRID_UNIT_PX") || !qgetenv("APP_ID").isEmpty(); }
    Q_INVOKABLE void copy(const QString &text) { QGuiApplication::clipboard()->setText(text); }
    Q_INVOKABLE QString pasted() const { return QGuiApplication::clipboard()->text(); }
    Q_INVOKABLE QString localPath(const QUrl &url) const { return url.isLocalFile() ? url.toLocalFile() : url.toString(); }
    Q_INVOKABLE QString nameOf(const QString &path) const { return QFileInfo(path).fileName(); }
};

// Which build of the model library suits this phone's processor (package/in-kit.sh makes them).
static QString modelFor(const QString &models) {
    QFile f(QStringLiteral("/proc/cpuinfo"));
    QList<QByteArray> has;
    if (f.open(QIODevice::ReadOnly)) {
        // Big and small cores can differ; what every one of them has is what counts.
        bool first = true;
        for (const QByteArray &line : f.readAll().split('\n')) {
            if (!line.startsWith("Features") && !line.startsWith("flags")) continue;
            const QList<QByteArray> these = line.mid(line.indexOf(':') + 1).simplified().split(' ');
            if (first) has = these;
            else has.erase(std::remove_if(has.begin(), has.end(), [&](const QByteArray &x) { return !these.contains(x); }), has.end());
            first = false;
        }
    }
    const auto all = [&](std::initializer_list<const char *> names) { return std::all_of(names.begin(), names.end(), [&](const char *n) { return has.contains(n); }); };
    QStringList fit;
    if (all({"asimddp", "asimdhp", "i8mm"})) fit << QStringLiteral("i8mm");
    if (all({"asimddp", "asimdhp"})) fit << QStringLiteral("dot");
    if (all({"avx2", "fma", "f16c", "bmi2"})) fit << QStringLiteral("avx2");
    for (const QString &kind : fit)
        if (QDir(models).exists(kind)) return kind;
    return QStringLiteral("plain");
}

static QString coreProgram(const QString &app, QStringList *arguments) {
    // A test, or someone working on the app, can put another core in its place.
    const QString other = qEnvironmentVariable("FONEBREW_CORE");
    if (!other.isEmpty()) {
        QStringList words = other.split(QLatin1Char(' '));
        words.removeAll(QString());
        const QString program = words.takeFirst();
        *arguments = words;
        return program;
    }
    const QString data = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    const QString cache = QStandardPaths::writableLocation(QStandardPaths::CacheLocation);
    QDir().mkpath(data);
    QDir().mkpath(cache);
    const QString core = app + QStringLiteral("/core/");
    const QString temp = cache + QStringLiteral("/tmp");
    QDir(temp).removeRecursively();
    QDir().mkpath(temp);
    // The shell and its tools in the package, the only ones a confined app may run.
    const QByteArray tools = QFile::encodeName(core + QStringLiteral("tools"));
    qputenv("FONEBREW_TOOLS", tools);
    qputenv("PATH", tools + ':' + qgetenv("PATH"));
    *arguments = QStringList{
        // A phone's memory goes to the model, so the core gives back what it doesn't use.
        QStringLiteral("-XX:+UseSerialGC"), QStringLiteral("-XX:MaxRAMPercentage=20"), QStringLiteral("-XX:MinHeapFreeRatio=10"), QStringLiteral("-XX:MaxHeapFreeRatio=30"),
        // Neither of these can be read or written from inside the confinement.
        QStringLiteral("-XX:-UsePerfData"), QStringLiteral("-XX:-UseContainerSupport"),
        QStringLiteral("-XX:SharedArchiveFile=") + core + QStringLiteral("fonebrew.jsa"),
        // The output carries messages, so whatever Java itself has to say goes beside it.
        QStringLiteral("-Xlog:disable"), QStringLiteral("-Xlog:all=error:stderr"), QStringLiteral("-XX:+DisplayVMOutputToStderr"),
        QStringLiteral("-XX:ErrorFile=") + cache + QStringLiteral("/java-fault.log"),
        QStringLiteral("-Djava.awt.headless=true"), QStringLiteral("-Djava.io.tmpdir=") + temp,
        QStringLiteral("-Djava.library.path=") + core + QStringLiteral("model/") + modelFor(core + QStringLiteral("model")),
        QStringLiteral("-cp"), core + QStringLiteral("jars/fonebrew-core.jar"), QStringLiteral("dev.fonebrew.ubuntu.MainKt"), data, cache};
    return core + QStringLiteral("jre/bin/java");
}

#ifdef FONEBREW_LOOK
// Only in the build that takes pictures: goes to each place named in a script and saves what is there.
static void look(QQmlApplicationEngine &engine) {
    QFile f(qEnvironmentVariable("FONEBREW_LOOK"));
    if (!f.open(QIODevice::ReadOnly)) return;
    auto *window = qobject_cast<QQuickWindow *>(engine.rootObjects().first());
    auto *places = new QJsonArray(QJsonDocument::fromJson(f.readAll()).array());
    auto *next = new std::function<void()>;
    *next = [=, &engine] {
        if (places->isEmpty()) { qApp->quit(); return; }
        const QJsonObject o = places->takeAt(0).toObject();
        QQmlExpression act(qmlContext(window), window, o.value(QLatin1String("do")).toString());
        act.evaluate();
        if (act.hasError()) qWarning("look: %s", qPrintable(act.error().toString()));
        QTimer::singleShot(o.value(QLatin1String("wait")).toInt(700), window, [=] {
            const QString name = o.value(QLatin1String("save")).toString();
            if (!name.isEmpty()) window->grabWindow().save(qEnvironmentVariable("FONEBREW_LOOK_TO") + QLatin1Char('/') + name + QStringLiteral(".png"));
            (*next)();
        });
    };
    QTimer::singleShot(900, window, *next);
}
#endif

int main(int argc, char *argv[]) {
    QGuiApplication::setAttribute(Qt::AA_UseHighDpiPixmaps);
    QGuiApplication app(argc, argv);
    // The name is the package's: a confined app may write only under it.
    QGuiApplication::setApplicationName(QStringLiteral(FONEBREW_PACKAGE));
    QGuiApplication::setApplicationDisplayName(QStringLiteral("Fonebrew"));
    QGuiApplication::setApplicationVersion(QStringLiteral(FONEBREW_VERSION));

    // The package's folder. The program sits in it, or in its own bin folder.
    QDir here(QCoreApplication::applicationDirPath());
    while (!here.exists(QStringLiteral("qml")) && here.cdUp()) {}
    const QString root = here.absolutePath();

    for (const QFileInfo &f : QDir(root + QStringLiteral("/assets/fonts")).entryInfoList({QStringLiteral("*.ttf")}))
        QFontDatabase::addApplicationFont(f.absoluteFilePath());
    QGuiApplication::setFont(QFont(QStringLiteral("Plus Jakarta Sans")));

    qmlRegisterType<Topic>("Fonebrew", 1, 0, "Topic");
    qmlRegisterType<KeyedModel>("Fonebrew", 1, 0, "KeyedModel");
    qmlRegisterType<Cell>("Fonebrew", 1, 0, "Cell");
    qmlRegisterType<Glyph>("Fonebrew", 1, 0, "Glyph");

    Core core;
    Topic::setCore(&core);
    Phone phone;
    QQmlApplicationEngine engine;
    QQmlEngine::setObjectOwnership(&core, QQmlEngine::CppOwnership);
    engine.rootContext()->setContextProperty(QStringLiteral("Core"), &core);
    engine.rootContext()->setContextProperty(QStringLiteral("Phone"), &phone);
    engine.addImportPath(root + QStringLiteral("/qml"));

    QStringList arguments;
    const QString program = coreProgram(root, &arguments);
    core.start(program, arguments);

    engine.load(QUrl::fromLocalFile(root + QStringLiteral("/qml/Main.qml")));
    if (engine.rootObjects().isEmpty()) return 1;
#ifdef FONEBREW_LOOK
    look(engine);
#endif
    return app.exec();
}

#include "main.moc"
