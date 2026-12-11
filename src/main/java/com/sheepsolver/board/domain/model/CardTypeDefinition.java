package com.sheepsolver.board.domain.model;

/**
 * 表示一个逻辑牌型对应的图案描述
 *
 * @param type          游戏协议中的牌型编号
 * @param name          牌型中文名称
 * @param iconResource  牌型图标的 classpath 资源路径
 *
 * @author Lunerith
 * @since 1.0.0
 */
public record CardTypeDefinition(int type, String name, String iconResource) {

    /** 校验牌型图案描述 */
    public CardTypeDefinition {
        if (type <= 0) throw new IllegalArgumentException("牌型编号必须大于 0");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("牌型名称不能为空");
        if (iconResource == null || iconResource.isBlank()) throw new IllegalArgumentException("牌型图标资源不能为空");
    }
}
