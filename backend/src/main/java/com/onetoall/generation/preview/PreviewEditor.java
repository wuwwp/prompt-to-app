package com.onetoall.generation.preview;

import com.onetoall.generation.protocol.FilePaths;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * 预览副本与生成产物之间的全部差异集中在这里：编辑模式给 HTML 注入点选脚本，
 * 查看模式原样返回，因此下载与部署拿到的始终是纯净文件。
 */
@Component
public class PreviewEditor {

    static final String SCRIPT_PATH = "/editor.js";
    static final String SCRIPT_TAG = "<script src=\"" + SCRIPT_PATH + "\"></script>";

    private final String script;

    public PreviewEditor() {
        this.script = readScript();
    }

    public String script() {
        return script;
    }

    public String decorate(String path, String content, PreviewMode mode) {
        if (mode != PreviewMode.EDIT || !FilePaths.isHtml(path)) {
            return content;
        }
        if (content.contains(SCRIPT_TAG)) {
            return content;
        }
        int body = content.lastIndexOf("</body>");
        return body < 0
                ? content + SCRIPT_TAG
                : content.substring(0, body) + SCRIPT_TAG + content.substring(body);
    }

    private static String readScript() {
        try {
            return new ClassPathResource("preview/editor.js")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("预览编辑脚本缺失", ex);
        }
    }
}
