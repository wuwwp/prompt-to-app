package com.onetoall.support;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;

/** 单测没有 Spring 容器，手动初始化 MyBatis-Plus 的 Lambda 字段缓存。 */
public final class TableInfoSupport {

    private TableInfoSupport() {
    }

    public static void init(Class<?>... entities) {
        MybatisConfiguration configuration = new MybatisConfiguration();
        for (Class<?> entity : entities) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), entity);
        }
    }
}
