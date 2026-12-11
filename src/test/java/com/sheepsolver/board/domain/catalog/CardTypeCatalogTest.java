package com.sheepsolver.board.domain.catalog;

import com.sheepsolver.board.domain.model.CardTypeDefinition;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 牌型图案目录测试
 *
 * @author Lunerith
 * @since 1.0.0
 */
class CardTypeCatalogTest {

    /** 验证已知牌型和图标资源能够一一对应 */
    @Test
    void mapsAllKnownTypesToExistingResources() {
        assertEquals(17, CardTypeCatalog.all().size());

        for (CardTypeDefinition definition : CardTypeCatalog.all()) {
            try (InputStream input = getClass().getResourceAsStream(definition.iconResource())) {
                assertNotNull(input, definition.iconResource());
            } catch (Exception exception) {
                throw new AssertionError("读取牌型图标资源失败：" + definition.iconResource(), exception);
            }
        }
    }

    /** 验证未知牌型不会阻止牌面还原 */
    @Test
    void unknownTypeReturnsEmptyDefinition() {
        assertTrue(CardTypeCatalog.find(0).isEmpty());
        assertTrue(CardTypeCatalog.find(18).isEmpty());
    }
}
