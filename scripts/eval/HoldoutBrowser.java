import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ScreenshotAnimations;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import com.microsoft.playwright.assertions.LocatorAssertions;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

/** 固定的浏览器验收标准。输入与预期由评测定义，独立于生产验收报告。 */
public class HoldoutBrowser {
    private record Check(String name, String status, String detail) {}

    public static void main(String[] args) throws Exception {
        String caseId = args[0];
        String phase = args[1];
        URI site = URI.create(args[2]).normalize();
        Path artifacts = Path.of(args[3]);
        String channel = Objects.requireNonNullElse(System.getenv("EVAL_BROWSER_CHANNEL"), "msedge");
        Path savedState = artifacts.resolve("equipment-browser.json");
        Files.createDirectories(artifacts);
        List<Check> results = new ArrayList<>();
        try (Playwright playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
             Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setChannel(channel))) {
            var options = new Browser.NewContextOptions().setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                    .setAcceptDownloads(false).setViewportSize(900, 900);
            if ("edit".equals(phase)) options.setStorageStatePath(savedState);
            try (BrowserContext context = browser.newContext(options)) {
                context.route("**/*", route -> {
                    URI target = URI.create(route.request().url()).normalize();
                    if ("GET".equals(route.request().method())
                            && Objects.equals(target.getScheme(), site.getScheme())
                            && Objects.equals(target.getAuthority(), site.getAuthority())
                            && target.getRawPath() != null && target.getRawPath().startsWith(site.getRawPath())
                            && !target.getRawPath().contains("%")) route.resume();
                    else route.abort();
                });
                context.routeWebSocket("**/*", socket -> socket.close());
                Page page = context.newPage();
                page.setDefaultTimeout(2_500);
                page.setDefaultNavigationTimeout(8_000);
                page.onDialog(dialog -> {
                    if ("confirm".equals(dialog.type())) dialog.accept();
                    else dialog.dismiss();
                });
                var response = page.navigate(site.toString(), new Page.NavigateOptions()
                        .setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
                if (response == null || !response.ok()) {
                    results.add(new Check("产物可访问", "FAILED", "预览或发布地址未返回成功响应"));
                } else {
                    switch (caseId + "/" + phase) {
                        case "shipping/generate" -> shipping(page, results);
                        case "equipment/generate" -> equipment(page, results);
                        case "equipment/seed" -> check(results, "发布页写入旧记录", () -> addEquipment(page, "云台支架"));
                        case "equipment/edit" -> editedEquipment(page, results);
                        case "signal/generate" -> signal(page, results);
                        case "characters/generate" -> characters(page, results);
                        default -> throw new IllegalArgumentException("未知评测用例：" + caseId + "/" + phase);
                    }
                    if (!"seed".equals(phase)) {
                        check(results, "390 像素视口无横向滚动", () -> {
                            page.setViewportSize(390, 844);
                            if (Boolean.TRUE.equals(page.evaluate("document.documentElement.scrollWidth > innerWidth"))) {
                                throw new AssertionError("页面出现横向溢出");
                            }
                        });
                    }
                }
                if ("seed".equals(phase) && results.stream().allMatch(result -> "PASSED".equals(result.status()))) {
                    context.storageState(new BrowserContext.StorageStateOptions().setPath(savedState));
                }
                page.screenshot(new Page.ScreenshotOptions().setAnimations(ScreenshotAnimations.DISABLED)
                        .setPath(artifacts.resolve(caseId + "-" + phase + ".png")));
            }
        }
        System.out.println(new ObjectMapper().writeValueAsString(results));
    }

    private static void shipping(Page page, List<Check> results) {
        check(results, "1 公斤仍按基础费用", () -> shippingPrice(page, "1", "8.00"));
        check(results, "1.01 公斤向上取一档", () -> shippingPrice(page, "1.01", "12.50"));
        check(results, "2.01 公斤向上取两档并更新原结果", () -> shippingPrice(page, "2.01", "17.00"));
    }

    private static void shippingPrice(Page page, String weight, String price) {
        input(page, "包裹重量").fill(weight);
        button(page, "计算运费").click();
        // Playwright 将正则交给浏览器，使用 JavaScript 也支持的字面小数点转义。
        assertThat(page.getByText(Pattern.compile("^运费\\s*" + price.replace(".", "\\.") + "\\s*元$"))).isVisible();
    }

    private static void equipment(Page page, List<Check> results) {
        check(results, "新增两种器材并刷新保留", () -> {
            addEquipment(page, "无线发射器");
            addEquipment(page, "铝合金灯架");
            reload(page);
            assertThat(returnButton(page, "无线发射器")).isVisible();
            assertThat(returnButton(page, "铝合金灯架")).isVisible();
        });
        check(results, "归还一条只移除目标且刷新后仍移除", () -> {
            returnButton(page, "无线发射器").click();
            reload(page);
            assertThat(returnButton(page, "无线发射器")).hasCount(0);
            assertThat(returnButton(page, "铝合金灯架")).isVisible();
        });
    }

    private static void editedEquipment(Page page, List<Check> results) {
        check(results, "原发布地址仍可读到第一版写入的记录", () -> {
            assertThat(returnButton(page, "云台支架")).isVisible();
            count(page, 1);
        });
        check(results, "登记后数量上升，归还后下降，刷新后仍正确", () -> {
            addEquipment(page, "桌面投影仪");
            count(page, 2);
            returnButton(page, "云台支架").click();
            count(page, 1);
            reload(page);
            count(page, 1);
            assertThat(returnButton(page, "桌面投影仪")).isVisible();
            assertThat(returnButton(page, "云台支架")).hasCount(0);
        });
    }

    private static void signal(Page page, List<Check> results) {
        check(results, "初始红灯，点击三次依次绿、黄、红", () -> {
            state(page, "红");
            for (String color : List.of("绿", "黄", "红")) {
                button(page, "下一状态").click();
                state(page, color);
            }
        });
        check(results, "从绿灯复位，继续点击回到绿灯", () -> {
            reload(page);
            button(page, "下一状态").click();
            state(page, "绿");
            button(page, "复位").click();
            state(page, "红");
            button(page, "下一状态").click();
            state(page, "绿");
        });
    }

    private static void characters(Page page, List<Check> results) {
        check(results, "可见标签和占位提示独立且标签关联输入框", () -> {
            assertThat(page.getByText("正文", new Page.GetByTextOptions().setExact(true))).isVisible();
            assertThat(input(page, "正文")).hasAttribute("placeholder", "在此输入文字");
        });
        check(results, "边输入边计数、空格计入、清空归零", () -> {
            var field = input(page, "正文");
            for (var sample : List.of(Map.entry("红蓝", 2), Map.entry("红 蓝绿", 4), Map.entry("", 0))) {
                field.fill(sample.getKey());
                assertRenderedText(page, Pattern.compile("字符数\\s*" + sample.getValue() + "(?![0-9])"));
            }
        });
    }

    private static void check(List<Check> results, String name, Runnable action) {
        try {
            action.run();
            results.add(new Check(name, "PASSED", ""));
        } catch (AssertionError | PlaywrightException ex) {
            String message = ex.getMessage();
            results.add(new Check(name, "FAILED", message == null ? ex.getClass().getSimpleName()
                    : message.substring(0, Math.min(700, message.length()))));
        }
    }

    private static Locator button(Page page, String label) {
        return page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(label).setExact(true));
    }

    private static Locator input(Page page, String label) {
        return page.getByLabel(label, new Page.GetByLabelOptions().setExact(true));
    }

    private static Locator returnButton(Page page, String name) {
        return button(page, "归还 " + name);
    }

    private static void addEquipment(Page page, String name) {
        input(page, "器材名称").fill(name);
        button(page, "登记借出").click();
        assertThat(returnButton(page, name)).isVisible();
    }

    private static void count(Page page, int n) {
        assertRenderedText(page, Pattern.compile("当前借出\\s*" + n + "\\s*件"));
    }

    private static void assertRenderedText(Page page, Pattern expected) {
        assertThat(page.locator("body")).containsText(expected,
                new LocatorAssertions.ContainsTextOptions().setUseInnerText(true));
    }

    private static void state(Page page, String color) {
        assertThat(page.getByText(Pattern.compile("^当前\\s*[：:]\\s*" + color + "灯$"))).isVisible();
    }

    private static void reload(Page page) {
        page.reload(new Page.ReloadOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
    }
}
