package com.sheepsolver;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Scanner;
import java.util.stream.Collectors;
import java.io.Console;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.sheepsolver.board.BoardCaptureService;
import com.sheepsolver.board.CapturedMatch;
import com.sheepsolver.board.GameLevel;
import com.sheepsolver.guide.SolutionGuideWriter;
import com.sheepsolver.solver.GameSolver;
import com.sheepsolver.solver.SolveResult;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Slf4j
@Component
@ConditionalOnProperty(name = "sheep.ui", havingValue = "cli")
@AllArgsConstructor
public class SheepCommandLineRunner implements CommandLineRunner {

    private final SheepProxyService sheepProxyService;
    private final BoardCaptureService boardCaptureService;
    private final GameSolver gameSolver;
    private final SolutionGuideWriter solutionGuideWriter;
    private static final Scanner SCANNER = new Scanner(System.in);

    @Override
    public void run(String @NonNull ... args) {
        char[] caPassword = null;
        try {
            caPassword = promptForCaPassword();
            sheepProxyService.startProxy(caPassword);
            Arrays.fill(caPassword, '\0');
            caPassword = null;
            printHelp();
            runInteractive();
        } finally {
            sheepProxyService.stopProxy();
            if (caPassword != null) Arrays.fill(caPassword, '\0');
        }
    }

    private char[] promptForCaPassword() {
        if (sheepProxyService.caKeyStoreExists()) {
            return readPassword("输入已有 MITM CA 密钥库密码：");
        }

        while (true) {
            char[] password = readPassword("首次启动，请设置 MITM CA 密钥库密码（至少 12 位）：");
            if (password.length < 12) {
                Arrays.fill(password, '\0');
                System.out.println("密码至少需要 12 位，请重新输入。");
                continue;
            }

            char[] confirmation = readPassword("请再次输入密码确认：");
            if (Arrays.equals(password, confirmation)) {
                Arrays.fill(confirmation, '\0');
                return password;
            }

            Arrays.fill(password, '\0');
            Arrays.fill(confirmation, '\0');
            System.out.println("两次密码不一致，请重新设置。");
        }
    }

    private char[] readPassword(String prompt) {
        Console console = System.console();
        if (console != null) {
            char[] password = console.readPassword("%s", prompt);
            if (password == null) throw new IllegalStateException("无法从控制台读取密码");
            return password;
        }

        log.warn("当前启动终端不支持隐藏密码输入，输入内容可能显示在屏幕上");
        System.out.print(prompt);
        System.out.flush();
        if (!SCANNER.hasNextLine()) throw new IllegalStateException("输入流已关闭，无法读取密钥库密码");
        return SCANNER.nextLine().toCharArray();
    }

    private void runInteractive() {
        BlockingQueue<String> inputLines = new LinkedBlockingQueue<>();
        Thread inputReader = new Thread(() -> {
            while (SCANNER.hasNextLine()) inputLines.offer(SCANNER.nextLine());
            inputLines.offer("__EOF__");
        }, "sheep-console-input");
        inputReader.setDaemon(true);
        inputReader.start();

        CapturedMatch pendingMatch = null;
        System.out.print("sheep> ");
        System.out.flush();
        while (true) {
            CapturedMatch capturedMatch = boardCaptureService.pollCapturedMatch();
            if (capturedMatch != null) {
                pendingMatch = capturedMatch;
                int totalCards = capturedMatch.levels().stream().mapToInt(level -> level.cards().size()).sum();
                log.info("已拿到牌局 {}：{} 关，共 {} 张牌。输入 solve/y 求解，n 跳过。",
                        capturedMatch.id(), capturedMatch.levels().size(), totalCards);
                System.out.print("sheep> ");
                System.out.flush();
            }

            String line;
            try {
                line = inputLines.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (line == null) continue;
            if ("__EOF__".equals(line)) {
                log.info("输入流已关闭，退出交互模式");
                return;
            }

            String command = line.trim();
            if (command.isEmpty()) continue;

            if ("n".equalsIgnoreCase(command) || "no".equalsIgnoreCase(command)) {
                if (pendingMatch == null) {
                    log.info("当前没有待处理的牌局");
                } else {
                    log.info("已跳过牌局 {} 的求解", pendingMatch.id());
                    pendingMatch = null;
                }
                System.out.print("sheep> ");
                System.out.flush();
                continue;
            }

            Optional<CommandEnums> parsedCommand = CommandEnums.fromInput(command);
            if (parsedCommand.isEmpty()) {
                log.warn("未知命令: {}", command);
                printHelp();
                System.out.print("sheep> ");
                System.out.flush();
                continue;
            }

            switch (parsedCommand.get()) {
                case HELP -> printHelp();
                case SOLVE -> {
                    if (pendingMatch == null) {
                        log.info("还没有捕获到待求解牌局，请在微信中进入一局游戏");
                    } else {
                        solveMatch(pendingMatch);
                        pendingMatch = null;
                    }
                }
                case EXIT -> {
                    sheepProxyService.stopProxy();
                    return;
                }
            }
            System.out.print("sheep> ");
            System.out.flush();
        }
    }

    private void solveMatch(CapturedMatch match) {
        log.debug("开始求解牌局 {}", match.id());
        List<SolveResult> results = new java.util.ArrayList<>();
        for (GameLevel level : match.levels()) {
            log.debug("正在求解第 {} 关：{} 张牌", level.levelIndex(), level.cards().size());
            SolveResult result = gameSolver.solve(level);
            results.add(result);
            if (result.solved()) {
                log.info("第 {} 关求解成功：{} 步，搜索 {} 个状态，耗时 {} ms",
                        level.levelIndex(), result.steps().size(), result.exploredStates(), result.elapsed().toMillis());
            } else {
                log.warn("第 {} 关求解失败：{}（搜索 {} 个状态，耗时 {} ms）",
                        level.levelIndex(), result.message(), result.exploredStates(), result.elapsed().toMillis());
            }
        }
        try {
            solutionGuideWriter.write(match, results);
        } catch (Exception e) {
            log.error("写入可视化步骤页面失败：{}", e.getMessage(), e);
        }
    }

    private void printHelp() {
        String commands = Arrays.stream(CommandEnums.values())
                .map(command -> "  %-10s %s".formatted(command.getCommand(), command.getDescription()))
                .collect(Collectors.joining("\n"));

        log.info("""
                羊了个羊牌局解析与求解工具

                当前命令:
                {}
                """, commands);
    }
}
