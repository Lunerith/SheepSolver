package com.sheepsolver.board.domain.catalog;

import com.sheepsolver.board.domain.model.CardTypeDefinition;
import lombok.experimental.UtilityClass;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Collections;

/**
 * 提供逻辑牌型到图案资源的映射
 *
 * @author Lunerith
 * @since 1.0.0
 */
@UtilityClass
public class CardTypeCatalog {

    private static final Map<Integer, CardTypeDefinition> DEFINITIONS = createDefinitions();

    /**
     * 查找指定编号的牌型图案
     *
     * @param type 游戏协议中的牌型编号
     * @return 已知牌型图案, 未知编号返回空
     */
    public Optional<CardTypeDefinition> find(int type) {
        return Optional.ofNullable(DEFINITIONS.get(type));
    }

    /**
     * 判断牌型编号是否存在图案映射
     *
     * @param type 游戏协议中的牌型编号
     * @return 是否存在映射
     */
    public boolean contains(int type) {
        return DEFINITIONS.containsKey(type);
    }

    /**
     * 返回全部牌型图案定义
     *
     * @return 按牌型编号排序的图案定义
     */
    public List<CardTypeDefinition> all() {
        return DEFINITIONS.values().stream().toList();
    }

    /**
     * 创建全部牌型图案定义
     *
     * @return 按牌型编号保存的图案定义
     */
    private Map<Integer, CardTypeDefinition> createDefinitions() {
        Map<Integer, CardTypeDefinition> definitions = new LinkedHashMap<>();
        add(definitions, 1, "草");
        add(definitions, 2, "胡萝卜");
        add(definitions, 3, "玉米");
        add(definitions, 4, "树桩");
        add(definitions, 5, "草叉");
        add(definitions, 6, "白菜");
        add(definitions, 7, "棉花");
        add(definitions, 8, "木槌");
        add(definitions, 9, "剪刀");
        add(definitions, 10, "牛奶");
        add(definitions, 11, "水桶");
        add(definitions, 12, "手套");
        add(definitions, 13, "铃铛");
        add(definitions, 14, "篝火");
        add(definitions, 15, "毛线团");
        add(definitions, 16, "麦捆");
        add(definitions, 17, "闪电");
        return Collections.unmodifiableMap(definitions);
    }

    /**
     * 添加一个牌型图案定义
     *
     * @param definitions 待写入的图案定义集合
     * @param type         游戏协议中的牌型编号
     * @param name         牌型中文名称
     */
    private void add(Map<Integer, CardTypeDefinition> definitions, int type, String name) {
        definitions.put(type, new CardTypeDefinition(type, name, "/card-icons/type-%02d.png".formatted(type)));
    }
}
