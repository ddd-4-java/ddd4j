package io.ddd4j.sample.spring.shiro;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 复用共享订单业务的独立 Spring 入口，默认采用明确的单进程演示存储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@SpringBootApplication(exclude = org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration.class)
public class SpringShiroSampleApplication {
    /**
     * 通过宿主框架的启动入口运行示例。
     *
     * @param args Spring Boot 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(SpringShiroSampleApplication.class, args);
    }
}
