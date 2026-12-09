package com.sheepsolver.desktop;

import com.sheepsolver.SheepProxyService;
import com.sheepsolver.SheepSolverApplication;
import com.sheepsolver.board.BoardCaptureService;
import com.sheepsolver.board.CapturedMatch;
import com.sheepsolver.guide.SolutionGuideWriter;
import com.sheepsolver.solver.GameSolver;
import com.sheepsolver.solver.SolveResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.web.WebView;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;

/** Desktop shell: controls on the left and the existing guide rendered in memory. */
public final class SheepDesktopApplication extends Application {
    private ConfigurableApplicationContext context;
    private SheepProxyService proxy;
    private BoardCaptureService capture;
    private GameSolver solver;
    private SolutionGuideWriter guide;
    private DesktopProxyController proxyController;
    private SheepProxyService.CertificateState initialCertificate;
    private String initialCertificateError;
    private String initialProxyStatus;
    private final ExecutorService tasks = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sheep-desktop-worker"); t.setDaemon(true); return t;
    });
    private PasswordField password, confirmation;
    private Button install, start, stop, solve;
    private Label status, certificateStatus, passwordHelp, matchStatus, resultStatus;
    private WebView web;
    private Timeline capturePoll;
    private CapturedMatch match;
    private boolean listening, busy;
    private boolean certificateVerified, installMode, createMode, solving;
    private long generation;
    private long solveSerial;
    private Future<?> solveTask;

    @Override public void init() {
        context = new SpringApplicationBuilder(SheepSolverApplication.class)
                .web(WebApplicationType.NONE).properties("sheep.ui=desktop").run(getParameters().getRaw().toArray(String[]::new));
        proxy = context.getBean(SheepProxyService.class);
        capture = context.getBean(BoardCaptureService.class);
        solver = context.getBean(GameSolver.class);
        guide = context.getBean(SolutionGuideWriter.class);
        proxyController = new DesktopProxyController(proxy, new WindowsProxyController());
        try { initialCertificate = proxy.inspectCertificate(); }
        catch (Exception e) { initialCertificateError = message(e); }
        try { initialProxyStatus = proxyController.status(); }
        catch (Exception e) { initialProxyStatus = "无法读取系统代理：" + message(e); }
    }

    @Override public void start(Stage stage) {
        Label title = new Label("Sheep Solver"); title.getStyleClass().add("app-title");
        Label subtitle = new Label("牌局捕获与解题助手"); subtitle.getStyleClass().add("subtitle");
        Label setup = section("01 证书与密码");
        createMode = needsNewCertificate(initialCertificate, proxy.caKeyStoreExists());
        passwordHelp = label(createMode ? "请设置并确认至少 12 位的新密码" : "输入已有证书密码", "muted");
        password = new PasswordField(); password.setPromptText("证书密码");
        confirmation = new PasswordField(); confirmation.setPromptText("再次输入新密码");
        confirmation.setVisible(createMode); confirmation.setManaged(createMode);
        installMode = createMode;
        String initialCertText = initialCertificateError != null ? "证书检查失败：" + initialCertificateError
                : initialCertificate == null || !initialCertificate.hasKeyStore() ? "未发现本程序证书，请创建并安装"
                : initialCertificate.trusted() ? "已发现受信任的证书，请验证密码" : "已发现密钥库，证书未受信任，请验证原密码后安装";
        certificateStatus = label(initialCertText, "muted");
        install = button(installMode ? "创建并安装证书" : "验证密码", "secondary");
        Label trustNote = label("安装到当前用户的受信任根证书库，Windows 可能要求确认。", "hint");
        Label proxyTitle = section("02 监听牌局");
        status = label(initialProxyStatus, "status");
        Label proxyHint = label("启动时自动配置系统代理，停止时恢复先前设置。", "hint");
        start = button("启动监听", "primary"); stop = button("停止监听", "secondary");
        HBox actions = new HBox(8, start, stop); HBox.setHgrow(start, Priority.ALWAYS); HBox.setHgrow(stop, Priority.ALWAYS);
        Label boardTitle = section("03 牌局与求解");
        matchStatus = label("等待捕获牌局", "muted");
        resultStatus = label("捕获后开始求解", "hint");
        capture.setCaptureStartListener(event -> Platform.runLater(() -> {
            if (!capture.isCurrentCapture(event.generation())) return;
            invalidateCurrentMatch();
            matchStatus.setText("正在捕获：" + event.mode().label());
            resultStatus.setText("等待本次牌局数据…");
            web.getEngine().loadContent(emptyPage(), "text/html");
            refreshButtons();
        }));
        capture.setCaptureErrorListener(error -> Platform.runLater(() -> {
            if (!capture.isCurrentCapture(error.generation())) return;
            invalidateCurrentMatch();
            matchStatus.setText("没有可用的当前牌局");
            resultStatus.setText("捕获失败：" + error.message());
            web.getEngine().loadContent(emptyPage(), "text/html");
            refreshButtons();
        }));
        solve = button("开始求解", "primary");
        Label footer = label("解题步骤仅供手动操作；重新开始牌局后请重新捕获。", "hint");
        VBox controls = new VBox(10, title, subtitle, separator(), setup, passwordHelp, password, confirmation,
                certificateStatus, install, trustNote, separator(), proxyTitle, status, proxyHint, actions,
                separator(), boardTitle, matchStatus, resultStatus, solve, new Region(), footer);
        controls.getStyleClass().add("sidebar"); VBox.setVgrow(controls.getChildren().get(controls.getChildren().size()-2), Priority.ALWAYS);
        controls.setPrefWidth(310); controls.setMinWidth(280); controls.setMaxWidth(340);
        ScrollPane sidebar = new ScrollPane(controls); sidebar.setFitToWidth(true); sidebar.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER); sidebar.getStyleClass().add("sidebar-scroll");
        web = new WebView(); web.setContextMenuEnabled(false);
        web.getEngine().loadContent(emptyPage(), "text/html");
        BorderPane root = new BorderPane(); root.setLeft(sidebar); root.setCenter(web);
        Scene scene = new Scene(root, 1500, 900); scene.getStylesheets().add(getClass().getResource("/desktop.css").toExternalForm());
        stage.getIcons().add(new Image(getClass().getResourceAsStream("/app-icon.png")));
        stage.setTitle("Sheep Solver · 牌局助手"); stage.setScene(scene); stage.setMinWidth(1000); stage.setMinHeight(680); stage.show();
        install.setOnAction(e -> checkOrInstallCertificate());
        password.textProperty().addListener((o, oldValue, newValue) -> {
            certificateVerified = false;
            if (!createMode) installMode = false;
            install.setText(installMode ? "创建并安装证书" : "验证密码");
            certificateStatus.setText(createMode ? "请设置并确认新密码" : "请输入密码并验证证书");
            refreshButtons();
        });
        start.setOnAction(e -> startProxy());
        stop.setOnAction(e -> stopProxy(false, stage));
        solve.setOnAction(e -> solveMatch());
        stage.setOnCloseRequest(e -> {
            if (busy && !solving) {
                e.consume(); status.setText("请等待当前操作完成后退出");
            } else if (listening) {
                e.consume();
                if (solving) invalidateCurrentMatch();
                stopProxy(true, stage);
            }
        });
        refreshButtons();
        capturePoll = new Timeline(new KeyFrame(Duration.millis(300), e -> pollCapture()));
        capturePoll.setCycleCount(Timeline.INDEFINITE); capturePoll.play();
    }

    private void checkOrInstallCertificate() {
        char[] secret = readPassword(); if (secret == null) return;
        boolean doInstall = installMode;
        boolean doCreate = createMode;
        setBusy(true); certificateStatus.setText(doInstall ? "正在安装证书，请留意 Windows 确认窗口…" : "正在验证密码和证书…");
        tasks.execute(() -> {
            boolean created = false;
            try {
                if (doCreate) { proxy.createCertificate(secret); created = true; }
                if (doInstall) proxy.installCertificate(secret);
                boolean trusted = doInstall || proxy.prepareCertificate(secret);
                Platform.runLater(() -> {
                    if (trusted) {
                        certificateVerified = true;
                        createMode = false;
                        certificateStatus.setText("密码正确，证书已安装并受信任");
                        finishPasswordSetup();
                        install.setText("证书已验证");
                    } else {
                        installMode = true;
                        certificateStatus.setText("密码正确，但证书未安装，请点击安装证书");
                        install.setText("安装证书");
                    }
                    setBusy(false);
                });
            } catch (Exception ex) {
                boolean wasCreated = created;
                Platform.runLater(() -> {
                    if (wasCreated) { createMode = false; installMode = true; finishPasswordSetup(); install.setText("安装证书"); }
                    certificateStatus.setText((doInstall ? "证书安装失败：" : "证书验证失败：") + message(ex));
                    setBusy(false);
                });
            }
            finally { Arrays.fill(secret, '\0'); }
        });
    }

    private void startProxy() {
        char[] secret = readPassword(); if (secret == null) return;
        setBusy(true); status.setText("正在启动监听…");
        tasks.execute(() -> {
            try {
                proxyController.start(secret);
                Platform.runLater(() -> { listening = true; status.setText("监听中 · 系统代理 127.0.0.1:8899"); setBusy(false); });
            } catch (Exception ex) { Platform.runLater(() -> { status.setText("启动失败：" + message(ex)); setBusy(false); }); }
            finally { Arrays.fill(secret, '\0'); }
        });
    }

    private void stopProxy(boolean closeAfter, Stage stage) {
        setBusy(true);
        tasks.execute(() -> {
            try {
                boolean restored = proxyController.stop();
                Platform.runLater(() -> {
                    listening = false;
                    status.setText(restored ? "监听已停止，系统代理已恢复" : "系统代理被其他程序修改，请检查当前代理设置");
                    setBusy(false);
                    if (closeAfter && restored) stage.close();
                });
            }
            catch (Exception ex) { Platform.runLater(() -> { status.setText("停止失败：" + message(ex)); setBusy(false); }); }
        });
    }

    private void pollCapture() {
        CapturedMatch next, latest = null;
        while ((next = capture.pollCapturedMatch()) != null) latest = next;
        if (latest == null || !capture.isCurrentCapture(latest.generation())) return;
        match = latest; generation++;
        int count = match.levels().stream().mapToInt(level -> level.cards().size()).sum();
        matchStatus.setText("已捕获：" + match.mode().label() + " · " + match.levels().size() + " 关 · " + count + " 张牌");
        resultStatus.setText("点击开始求解");
        try { web.getEngine().loadContent(guide.render(match, List.of()), "text/html"); }
        catch (Exception ex) { resultStatus.setText("显示牌面失败：" + message(ex)); }
        refreshButtons();
    }

    private void solveMatch() {
        if (match == null || busy || !capture.isCurrentCapture(match.generation())) return;
        CapturedMatch current = match; long currentGeneration = generation;
        long currentSolve = ++solveSerial;
        solving = true; setBusy(true); resultStatus.setText("正在求解" + current.mode().label() + "，请稍候…");
        solveTask = tasks.submit(() -> {
            try {
                List<SolveResult> results = new ArrayList<>();
                for (var level : current.levels()) {
                    if (Thread.currentThread().isInterrupted()) return;
                    results.add(solver.solve(level));
                }
                String html = guide.render(current, results);
                long succeeded = results.stream().filter(SolveResult::solved).count();
                Platform.runLater(() -> {
                    if (currentSolve != solveSerial) return;
                    if (currentGeneration == generation && capture.isCurrentCapture(current.generation())) {
                        web.getEngine().loadContent(html, "text/html");
                        resultStatus.setText("求解完成：" + succeeded + "/" + results.size() + " 关找到路线");
                    } else resultStatus.setText("新牌局已捕获，请重新求解");
                    solving = false; setBusy(false);
                });
            } catch (Exception ex) { Platform.runLater(() -> { if (currentSolve == solveSerial) { resultStatus.setText("求解失败：" + message(ex)); solving = false; setBusy(false); } }); }
        });
    }

    private void invalidateCurrentMatch() {
        match = null;
        generation++;
        if (solving) {
            solveSerial++;
            if (solveTask != null) solveTask.cancel(true);
            solving = false;
            busy = false;
        }
    }

    private char[] readPassword() {
        String value = password.getText();
        if (value.isEmpty()) { certificateStatus.setText("请输入证书密码"); return null; }
        if (createMode && (value.length() < 12 || !value.equals(confirmation.getText()))) {
            certificateStatus.setText("新密码至少 12 位，且两次输入需一致"); return null;
        }
        return value.toCharArray();
    }
    private void finishPasswordSetup() { confirmation.clear(); confirmation.setVisible(false); confirmation.setManaged(false); passwordHelp.setText("输入已有证书密码"); }
    private void setBusy(boolean value) { busy = value; refreshButtons(); }
    private void refreshButtons() {
        install.setDisable(busy || listening || certificateVerified);
        start.setDisable(busy || listening || !certificateVerified);
        stop.setDisable(busy || !listening);
        solve.setDisable(busy || match == null);
        password.setDisable(busy || listening);
        confirmation.setDisable(busy || listening);
    }
    private static String message(Exception ex) { return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage(); }
    static boolean needsNewCertificate(SheepProxyService.CertificateState state, boolean keyStoreExists) {
        return state != null ? !state.hasKeyStore() : !keyStoreExists;
    }
    private static Label label(String text, String style) { Label l = new Label(text); l.setWrapText(true); l.setMaxWidth(Double.MAX_VALUE); l.getStyleClass().add(style); return l; }
    private static Label section(String text) { return label(text, "section-title"); }
    private static Button button(String text, String style) { Button b = new Button(text); b.setMaxWidth(Double.MAX_VALUE); b.getStyleClass().add(style); return b; }
    private static Separator separator() { Separator s = new Separator(); VBox.setMargin(s, new Insets(4, 0, 4, 0)); return s; }
    private static String emptyPage() { return """
        <!doctype html><html lang="zh-CN"><meta charset="utf-8"><style>body{margin:0;background:#f4f2e9;font-family:'Microsoft YaHei',sans-serif;color:#415e49;display:grid;place-items:center;height:100vh}.empty{text-align:center;max-width:420px;padding:36px}.icon{font-size:52px}h1{font-size:24px}p{color:#839186;line-height:1.8}</style><div class="empty"><div class="icon">♧</div><h1>等待你的牌局</h1><p>在左侧启动监听，再进入游戏。捕获成功后，牌面与解题步骤将在这里显示。</p></div></html>
        """; }
    @Override public void stop() {
        if (capturePoll != null) capturePoll.stop();
        tasks.shutdownNow();
        if (proxyController != null) proxyController.close();
        if (context != null) context.close();
    }
}
