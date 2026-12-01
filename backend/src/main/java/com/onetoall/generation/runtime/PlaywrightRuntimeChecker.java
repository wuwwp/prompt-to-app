package com.onetoall.generation.runtime;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.ConsoleMessage;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.WaitUntilState;
import com.onetoall.config.AppProperties;
import com.onetoall.config.RuntimeCheckProperties;
import com.onetoall.generation.preview.DraftPreviewStore;
import com.onetoall.generation.protocol.GeneratedResources;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 用本机浏览器打开临时预览：收集控制台错误、未捕获异常和空页面。
 * 只允许预览源与白名单 CDN，避免生成代码访问内网或任意外链。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlaywrightRuntimeChecker implements RuntimeChecker {

    private static final int MAX_ERRORS = 5;

    private final AppProperties properties;
    private final RuntimeCheckProperties runtimeCheck;
    private final DraftPreviewStore draftStore;

    private volatile Playwright playwright;
    private volatile Browser browser;
    private boolean unavailable;

    @Override
    public RuntimeReport check(Map<String, String> files) {
        if (!runtimeCheck.enabled()) {
            return RuntimeReport.skipped("运行检查已关闭");
        }
        if (!ensureBrowser()) {
            return RuntimeReport.skipped("没有可用的浏览器（" + runtimeCheck.channel() + "）");
        }
        String token = draftStore.put(files);
        String url = draftStore.url(properties.preview().baseUrl(), token);
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        BrowserContext context = browser.newContext();
        try {
            Page page = context.newPage();
            page.route("**/*", route -> {
                if (allowed(route)) {
                    route.resume();
                } else {
                    route.abort();
                }
            });
            page.onConsoleMessage(message -> collectConsole(message, errors));
            page.onPageError(error -> addError(errors, "JS 异常：" + error));
            page.navigate(url, new Page.NavigateOptions()
                    .setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                    .setTimeout(runtimeCheck.timeoutSeconds() * 1000.0));
            page.waitForTimeout(800);
            boolean visible = (boolean) page.evaluate(
                    "() => !!(document.body && document.body.innerText.trim())");
            if (!visible) {
                addError(errors, "页面没有可见内容");
            }
            if (!errors.isEmpty()) {
                String html = page.content();
                log.debug("runtime check errors, url={}, html={}", url,
                        html.substring(0, Math.min(4000, html.length())));
            }
            return errors.isEmpty() ? RuntimeReport.ok() : RuntimeReport.failed(errors);
        } catch (PlaywrightException ex) {
            log.warn("runtime check failed, url={}", url, ex);
            return RuntimeReport.failed(List.of("页面加载失败：" + trim(ex.getMessage())));
        } finally {
            context.close();
            draftStore.remove(token);
        }
    }

    private synchronized boolean ensureBrowser() {
        if (browser != null) {
            return true;
        }
        if (unavailable) {
            return false;
        }
        try {
            // 使用系统浏览器（Edge/Chrome），不在启动时下载 200MB Chromium
            playwright = Playwright.create(new Playwright.CreateOptions()
                    .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                    .setChannel(runtimeCheck.channel())
                    .setHeadless(true));
            return true;
        } catch (RuntimeException ex) {
            unavailable = true;
            log.warn("browser unavailable, runtime check disabled: {}", ex.getMessage());
            close();
            return false;
        }
    }

    private void collectConsole(ConsoleMessage message, List<String> errors) {
        if (!"error".equalsIgnoreCase(message.type())) {
            return;
        }
        String location = message.location() == null ? "" : message.location();
        if (location.contains("favicon.ico") || !isSelf(location)) {
            return;
        }
        addError(errors, "控制台：" + message.text());
    }

    private boolean isSelf(String location) {
        if (location == null || location.isBlank()) {
            return false;
        }
        return isSelfHost(hostOf(location));
    }

    private boolean allowed(Route route) {
        String url = route.request().url().toLowerCase(Locale.ROOT);
        if (url.startsWith("data:") || url.startsWith("about:") || url.startsWith("blob:")) {
            return true;
        }
        String host = hostOf(url);
        return isSelfHost(host) || (host != null && GeneratedResources.ALLOWED_HOSTS.contains(host));
    }

    private boolean isSelfHost(String host) {
        if (host == null) {
            return false;
        }
        String previewHost = hostOf(properties.preview().baseUrl());
        return host.equals(previewHost) || host.equals("127.0.0.1") || host.equals("localhost");
    }

    private static String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static void addError(List<String> errors, String message) {
        if (errors.size() < MAX_ERRORS) {
            errors.add(trim(message));
        }
    }

    private static String trim(String message) {
        if (message == null) {
            return "";
        }
        return message.length() > 300 ? message.substring(0, 300) + "..." : message;
    }

    @PreDestroy
    public void close() {
        try {
            if (browser != null) {
                browser.close();
                browser = null;
            }
            if (playwright != null) {
                playwright.close();
                playwright = null;
            }
        } catch (RuntimeException ignored) {
            // 关闭失败不影响退出
        }
    }
}
