package com.sheepsolver.guide;

import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** 数值牌型到本地游戏图标资源的映射。 */
final class CardIconCatalog {

    private static final Map<Integer, String> NAMES = Map.ofEntries(
            Map.entry(1, "草"),
            Map.entry(2, "胡萝卜"),
            Map.entry(3, "玉米"),
            Map.entry(4, "树桩"),
            Map.entry(5, "草叉"),
            Map.entry(6, "白菜"),
            Map.entry(7, "棉花"),
            Map.entry(8, "木槌"),
            Map.entry(9, "剪刀"),
            Map.entry(10, "牛奶"),
            Map.entry(11, "水桶"),
            Map.entry(12, "手套"),
            Map.entry(13, "铃铛"),
            Map.entry(14, "篝火"),
            Map.entry(15, "毛线团"),
            Map.entry(16, "麦捆"),
            Map.entry(17, "闪电"));

    private CardIconCatalog() {
    }

    static Map<Integer, Icon> load() throws IOException {
        Map<Integer, Icon> icons = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> entry : NAMES.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            String resourceName = "/card-icons/type-%02d.png".formatted(entry.getKey());
            try (InputStream input = CardIconCatalog.class.getResourceAsStream(resourceName)) {
                if (input == null) throw new IOException("牌型图标资源不存在：" + resourceName);
                String dataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(input.readAllBytes());
                icons.put(entry.getKey(), new Icon(entry.getValue(), dataUrl));
            }
        }
        return icons;
    }

    record Icon(String name, String dataUrl) {
    }
}
