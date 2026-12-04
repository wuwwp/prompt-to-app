package com.onetoall.generation.edit;

import java.util.List;

/**
 * 模型对一个元素的修改结果：新的元素源码、需要替换的样式规则，以及与元素相关的脚本改动。
 * 模型不返回任何偏移量，位置全部由平台按索引决定；脚本用 oldContent → newContent 精确替换。
 */
public record ElementPatch(String element, List<StylePatch> styles, List<ScriptPatch> scripts) {

    public record StylePatch(String id, String content) {
    }

    public record ScriptPatch(String path, String oldContent, String newContent) {
    }
}
