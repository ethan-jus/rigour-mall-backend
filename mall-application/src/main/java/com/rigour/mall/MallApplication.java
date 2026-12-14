package com.rigour.mall;

import com.rigour.mall.integration.cos.CosProperties;
import org.flywaydb.core.Flyway;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(CosProperties.class)
public class MallApplication {
    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("migrate")) {
            Flyway.configure()
                    .dataSource(required("MALL_DB_URL"), required("MALL_DB_USER"), required("MALL_DB_PASSWORD"))
                    .load().migrate();
            return;
        }
        SpringApplication.run(MallApplication.class, args);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("缺少环境变量 " + name);
        return value;
    }
}
