package com.sheepsolver.guide;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sheepsolver.board.CapturedMatch;
import com.sheepsolver.board.GameCard;
import com.sheepsolver.board.GameLevel;
import com.sheepsolver.solver.SolveResult;
import com.sheepsolver.solver.SolutionStep;
import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 将牌面和手动操作步骤写成可离线打开的 HTML。 */
@Slf4j
@Service
public class SolutionGuideWriter {

    private static final Path GUIDE_DIRECTORY = Path.of(System.getProperty("user.home"), ".sheepsolver", "guides");
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneId.systemDefault());
    private final ObjectMapper objectMapper = new ObjectMapper();

    public Path write(CapturedMatch match, List<SolveResult> results) throws IOException {
        Files.createDirectories(GUIDE_DIRECTORY);
        String timestamp = FILE_TIME.format(match.capturedAt());
        Path output = GUIDE_DIRECTORY.resolve("牌局-%s-%s.html".formatted(timestamp, match.id()));
        String html = render(match, results);
        Files.writeString(output, html, StandardCharsets.UTF_8);
        log.info("逐步解题页面已生成：{}", output.toAbsolutePath());
        if (Desktop.isDesktopSupported()) {
            try {
                Desktop.getDesktop().browse(output.toUri());
            } catch (Exception e) {
                log.warn("自动打开解题页面失败，请手动打开：{}", output.toAbsolutePath());
            }
        }
        return output;
    }

    /** Render directly into the desktop view without creating a file. */
    public String render(CapturedMatch match, List<SolveResult> results) throws IOException {
        String data = objectMapper.writeValueAsString(toJson(match, results)).replace("<", "\\u003c");
        return loadTemplate().replace("__BOARD_DATA__", data);
    }

    private String loadTemplate() throws IOException {
        try (InputStream input = getClass().getResourceAsStream("/guide-template.html")) {
            if (input == null) {
                throw new IOException("找不到牌局页面模板：/guide-template.html");
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private ObjectNode toJson(CapturedMatch match, List<SolveResult> results) throws IOException {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("id", match.id());
        root.put("mode", match.mode().label());
        root.put("capturedAt", match.capturedAt().toString());
        ObjectNode icons = root.putObject("icons");
        for (var entry : CardIconCatalog.load().entrySet()) {
            ObjectNode icon = icons.putObject(entry.getKey().toString());
            icon.put("name", entry.getValue().name());
            icon.put("src", entry.getValue().dataUrl());
        }
        ArrayNode levels = root.putArray("levels");
        for (int i = 0; i < match.levels().size(); i++) {
            GameLevel level = match.levels().get(i);
            SolveResult result = i < results.size() ? results.get(i) : null;
            ObjectNode levelNode = levels.addObject();
            levelNode.put("levelIndex", level.levelIndex());
            levelNode.put("levelKey", level.levelKey());
            levelNode.put("mapMd5", level.mapMd5());
            if (level.lightningConfig() != null) {
                levelNode.put("lightningType", level.lightningConfig().type());
                levelNode.put("lightningCollectCount", level.lightningConfig().collectCount());
            }
            levelNode.put("solved", result != null && result.solved());
            levelNode.put("pending", result == null);
            levelNode.put("solveMessage", result == null ? "未求解" : result.message());
            levelNode.put("exploredStates", result == null ? 0 : result.exploredStates());
            levelNode.put("elapsedMs", result == null ? 0 : result.elapsed().toMillis());
            ArrayNode cards = levelNode.putArray("cards");
            for (GameCard card : level.cards()) {
                ObjectNode node = cards.addObject();
                node.put("index", card.index());
                node.put("id", card.id());
                node.put("layer", card.layer());
                node.put("x", card.x());
                node.put("y", card.y());
                node.put("type", card.type());
                node.put("moldType", card.moldType());
                node.put("metaType", card.metaType());
            }
            ArrayNode steps = levelNode.putArray("steps");
            if (result != null && result.solved()) {
                for (SolutionStep step : result.steps()) {
                    ObjectNode node = steps.addObject();
                    node.put("number", step.number());
                    node.put("cardIndex", step.card().index());
                    node.put("cardId", step.card().id());
                    node.put("layer", step.card().layer());
                    node.put("x", step.card().x());
                    node.put("y", step.card().y());
                    node.put("type", step.card().type());
                    node.put("trayCountAfterClick", step.trayCountAfterClick());
                    node.put("clearedTriple", step.clearedTriple());
                    node.put("lightningTriggered", step.lightningTriggered());
                    node.put("sourceMoveOutSlot", step.sourceMoveOutSlot());
                    node.put("moveOutUsesAfterClick", step.moveOutUsesAfterClick());
                    ArrayNode autoCleared = node.putArray("autoClearedCardIndices");
                    step.autoClearedCards().forEach(card -> autoCleared.add(card.index()));
                }
            }
        }
        return root;
    }

}
