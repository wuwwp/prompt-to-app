package com.onetoall.generation.entity;

import org.apache.ibatis.reflection.Reflector;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;

class AppVersionTest {

    /** Lombok 的 getAbandoned() 与自定义的 boolean isAbandoned() 会组成歧义属性，MyBatis 反射直接失败。 */
    @Test
    void hasNoAmbiguousBeanGetter() {
        assertThatCode(() -> new Reflector(AppVersion.class)).doesNotThrowAnyException();
    }
}
