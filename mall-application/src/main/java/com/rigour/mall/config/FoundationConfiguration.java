package com.rigour.mall.config;

import com.rigour.mall.foundation.IdGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * 公共技术底座配置：雪花 ID 生成器、全局 Jackson 安全长整型序列化。
 */
@Configuration(proxyBeanMethods = false)
public class FoundationConfiguration {
    private static final long JS_MAX_SAFE_INTEGER = 9_007_199_254_740_991L;

    @Bean
    IdGenerator idGenerator(@Value("${mall.id.node-id:-1}") long nodeId) {
        if (nodeId >= 0) {
            return new IdGenerator(nodeId);
        }
        return IdGenerator.randomNode();
    }

    /**
     * 超过 JavaScript 安全整数范围（2^53 - 1）的 BIGINT（如雪花主键 ID）自动序列化为 String，
     * 避免前端精度丢失；total、version、expiresIn 等普通小整数保持 JSON Number。
     */
    @Bean
    JsonMapperBuilderCustomizer safeLongSerializerCustomizer() {
        ValueSerializer<Long> safeLongSerializer = new ValueSerializer<>() {
            @Override
            public void serialize(Long value, JsonGenerator gen, SerializationContext ctx) {
                if (value == null) {
                    gen.writeNull();
                } else if (Math.abs(value) > JS_MAX_SAFE_INTEGER) {
                    gen.writeString(value.toString());
                } else {
                    gen.writeNumber(value);
                }
            }
        };
        return builder -> {
            SimpleModule module = new SimpleModule("mall-safe-long");
            module.addSerializer(Long.class, safeLongSerializer);
            module.addSerializer(Long.TYPE, safeLongSerializer);
            // 整数件数、版本号与标识不能将小数静默截断为另一合法值。
            builder.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
            builder.addModule(module);
        };
    }
}
