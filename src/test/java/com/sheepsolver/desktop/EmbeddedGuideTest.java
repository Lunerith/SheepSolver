package com.sheepsolver.desktop;

import com.sheepsolver.board.*;
import com.sheepsolver.guide.SolutionGuideWriter;
import com.sheepsolver.solver.GameSolver;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.*;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.web.WebView;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class EmbeddedGuideTest {
    @Test void rendersAndAdvancesWithoutWritingHtml() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        assertTrue(started.await(10, TimeUnit.SECONDS));
        Platform.setImplicitExit(false);
        try {
            var cards = List.of(new GameCard(0, "1-0-0", 1, 0, 0, 1, 1, 0, 0),
                    new GameCard(1, "1-8-0", 1, 8, 0, 1, 1, 0, 0),
                    new GameCard(2, "1-16-0", 1, 16, 0, 1, 1, 0, 0));
            var level = new GameLevel(1, 1, "", cards);
            var match = new CapturedMatch("test", Instant.parse("2026-01-01T00:00:00Z"), List.of(level));
            var result = new GameSolver().solve(level);
            assertTrue(result.solved());
            String html = new SolutionGuideWriter().render(match, List.of(result));
            CountDownLatch loaded = new CountDownLatch(1);
            var view = new CompletableFuture<WebView>();
            Platform.runLater(() -> {
                try {
                    WebView web = new WebView();
                    Stage stage = new Stage();
                    stage.setScene(new Scene(web, 1170, 850));
                    stage.show();
                    web.getEngine().getLoadWorker().stateProperty().addListener((o, before, after) -> {
                        if (after == Worker.State.SUCCEEDED || after == Worker.State.FAILED) loaded.countDown();
                    });
                    view.complete(web);
                    web.getEngine().loadContent(html, "text/html");
                } catch (Throwable e) { view.completeExceptionally(e); loaded.countDown(); }
            });
            WebView web = view.get(10, TimeUnit.SECONDS);
            assertTrue(loaded.await(15, TimeUnit.SECONDS));
            assertEquals(Worker.State.SUCCEEDED, onFx(() -> web.getEngine().getLoadWorker().getState()));
            assertEquals(3, ((Number) onFx(() -> web.getEngine().executeScript("visibleCardIndices.size"))).intValue());
            assertEquals(3, ((Number) onFx(() -> web.getEngine().executeScript("document.querySelectorAll('#steps li').length"))).intValue());
            assertEquals(Boolean.FALSE, onFx(() -> web.getEngine().executeScript("document.documentElement.scrollHeight > document.documentElement.clientHeight")));
            onFx(() -> web.getEngine().executeScript("window.originalCard = DATA.levels[0].steps[0].cardIndex; window.originalStep = document.querySelector('#steps li')"));
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("visibleCardIndices.has(window.originalCard)")));
            onFx(() -> web.getEngine().executeScript("document.querySelector('.select-button').click()"));
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("!document.querySelector('.select-menu').hidden")));
            String first = (String) onFx(() -> web.getEngine().executeScript("document.querySelector('#stepnum').textContent"));
            onFx(() -> web.getEngine().executeScript("document.querySelector('#next').click()"));
            String second = (String) onFx(() -> web.getEngine().executeScript("document.querySelector('#stepnum').textContent"));
            assertNotEquals(first, second);
            assertTrue(second.contains("2"), second);
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("!visibleCardIndices.has(window.originalCard) && window.originalStep === document.querySelector('#steps li')")));
            onFx(() -> web.getEngine().executeScript("document.querySelector('#prev').click()"));
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("visibleCardIndices.has(window.originalCard)")));
            onFx(() -> web.getEngine().executeScript("window.autoCard = DATA.levels[0].cards.find(c => c.index !== window.originalCard).index; DATA.levels[0].steps[0].autoClearedCardIndices = [window.autoCard]; draw()"));
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("visibleCardIndices.has(window.autoCard)")));
            onFx(() -> web.getEngine().executeScript("document.querySelector('#next').click()"));
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("!visibleCardIndices.has(window.originalCard) && !visibleCardIndices.has(window.autoCard)")));
            onFx(() -> web.getEngine().executeScript("document.querySelector('#prev').click()"));
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("visibleCardIndices.has(window.originalCard) && visibleCardIndices.has(window.autoCard)")));
            String largeBoard;
            try (var input = getClass().getResourceAsStream("/world_255.json")) {
                assertNotNull(input);
                largeBoard = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
            onFx(() -> web.getEngine().executeScript("""
                    window.largeCards = %s.map((c,i) => ({index:i,id:String(i),type:c[0],x:c[1],y:c[2],layer:c[3]}));
                    window.largeSteps=window.largeCards.map(c=>({cardIndex:c.index,cardId:c.id,type:c.type,layer:c.layer,x:c.x,y:c.y,trayCountAfterClick:1}));
                    DATA.levels.push({levelIndex:2,cards:window.largeCards,steps:window.largeSteps,solved:true,exploredStates:0,elapsedMs:0});
                    const option=document.createElement('option');option.value='1';option.textContent='第二关';levelSelect.append(option);
                    levelSelect.value='1';levelSelect.onchange();
                    """.formatted(largeBoard)));
            assertEquals(255, ((Number) onFx(() -> web.getEngine().executeScript("visibleCardIndices.size"))).intValue());
            assertEquals(1, ((Number) onFx(() -> web.getEngine().executeScript("document.querySelectorAll('#board-wrap canvas').length"))).intValue());
            assertEquals(0, ((Number) onFx(() -> web.getEngine().executeScript("document.querySelectorAll('#board-wrap .tile').length"))).intValue());
            Number averageMs = (Number) onFx(() -> web.getEngine().executeScript("(()=>{const start=performance.now();for(let i=0;i<30;i++)draw();return (performance.now()-start)/30})()"));
            System.out.printf("255-card canvas redraw average: %.2f ms%n", averageMs.doubleValue());
            onFx(() -> web.getEngine().executeScript("document.querySelector('#next').click()"));
            assertEquals(254, ((Number) onFx(() -> web.getEngine().executeScript("visibleCardIndices.size"))).intValue());
            onFx(() -> web.getEngine().executeScript("document.querySelector('#prev').click()"));
            assertEquals(255, ((Number) onFx(() -> web.getEngine().executeScript("visibleCardIndices.size"))).intValue());
            onFx(() -> web.getEngine().executeScript("document.querySelectorAll('#steps button')[254].click()"));
            assertEquals(1, ((Number) onFx(() -> web.getEngine().executeScript("visibleCardIndices.size"))).intValue());
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("document.querySelectorAll('#steps button')[254].classList.contains('active')")));
            onFx(() -> web.getEngine().executeScript("document.querySelector('#reset').click()"));
            assertEquals(255, ((Number) onFx(() -> web.getEngine().executeScript("visibleCardIndices.size"))).intValue());
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("document.querySelectorAll('#steps button')[0].classList.contains('active')")));
            assertEquals(Boolean.TRUE, onFx(() -> web.getEngine().executeScript("layerSelect.value=String(DATA.levels[1].cards[0].layer); layerSelect.onchange(); visibleCardIndices.size > 0 && visibleCardIndices.size < 255")));
            onFx(() -> web.getEngine().executeScript("levelSelect.value='0';levelSelect.onchange();levelSelect.value='1';levelSelect.onchange();layerSelect.value='all';layerSelect.onchange()"));
            assertEquals(255, ((Number) onFx(() -> web.getEngine().executeScript("visibleCardIndices.size"))).intValue());
            onFx(() -> { ((Stage) web.getScene().getWindow()).setWidth(710); return null; });
            assertEquals("9px", onFx(() -> web.getEngine().executeScript("getComputedStyle(document.documentElement, '::-webkit-scrollbar').width")));
            assertEquals("9px", onFx(() -> web.getEngine().executeScript("getComputedStyle(document.querySelector('#board-wrap'), '::-webkit-scrollbar').width")));
        } finally { Platform.exit(); }
    }
    private static <T> T onFx(Callable<T> callable) throws Exception {
        FutureTask<T> task = new FutureTask<>(callable);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
