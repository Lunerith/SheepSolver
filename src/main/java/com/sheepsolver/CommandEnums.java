package com.sheepsolver;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public enum CommandEnums {

    HELP("help", "显示帮助", List.of("-h")),
    SOLVE("solve", "求解当前捕获的牌局", List.of("y", "yes")),
    EXIT("exit", "退出程序", List.of());

    private final String command;
    private final String description;
    private final List<String> aliases;

    public boolean matches(String input) {
        return command.equalsIgnoreCase(input) || aliases.stream().anyMatch(alias -> alias.equalsIgnoreCase(input));
    }

    public static Optional<CommandEnums> fromInput(String input) {
        return Arrays.stream(values())
                .filter(command -> command.matches(input))
                .findFirst();
    }
}
