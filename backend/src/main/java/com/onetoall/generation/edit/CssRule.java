package com.onetoall.generation.edit;

/**
 * 一条完整的 CSS 规则在文件中的区间，区间包含选择器与花括号。
 * id 只在一次编辑上下文中有效，用于让模型引用要替换的规则。
 */
public record CssRule(String id, String file, String selector, int start, int end) {

    public String text(String css) {
        return css.substring(start, end);
    }
}
