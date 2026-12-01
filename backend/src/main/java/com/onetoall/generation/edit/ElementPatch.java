package com.onetoall.generation.edit;

import java.util.List;

/**
 * 模型对一个元素的修改结果：新的元素源码，以及需要替换的样式规则。
 * 模型不返回任何偏移量，位置全部由平台按索引决定。
 */
public record ElementPatch(String element, List<StylePatch> styles) {

    public record StylePatch(String id, String content) {
    }
}
