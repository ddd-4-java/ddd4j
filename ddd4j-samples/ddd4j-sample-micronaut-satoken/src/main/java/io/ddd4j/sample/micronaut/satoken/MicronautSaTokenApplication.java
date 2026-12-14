package io.ddd4j.sample.micronaut.satoken;

import io.micronaut.runtime.Micronaut;

/**
 * 原生 Micronaut satoken 样例入口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MicronautSaTokenApplication {
    /**
     * 通过宿主框架的启动入口运行示例。
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        Micronaut.run(MicronautSaTokenApplication.class, args);
    }
}
