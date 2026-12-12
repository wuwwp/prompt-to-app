package com.onetoall.generation.runtime;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.WaitUntilState;
import com.onetoall.common.exception.TaskCanceledException;
import com.onetoall.generation.runtime.AcceptanceReport.Check;
import com.onetoall.generation.runtime.AcceptanceReport.Status;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

@Component
@RequiredArgsConstructor
public class BrowserAcceptance {
    private static final int MAX_SCENARIOS = 6;
    private static final int MAX_STEPS = 12;
    private static final double STEP_TIMEOUT = 1_500;
    private static final Set<String> KEYS = Set.of("Enter", "Space", "Tab", "Escape",
            "ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown");

    private final PlaywrightRuntimeChecker browser;
    private final ObjectMapper json;

    public record Scenario(String requirement, String unverified, List<Step> steps, boolean invalidPlan) {}

    public record Step(String action, String by, String target, String value) {
        boolean assertion() {
            return action.startsWith("expect_");
        }

        boolean needsTarget() {
            return !"reload".equals(action);
        }

        String description() {
            String verb = switch (action) {
                case "click" -> "点击";
                case "fill" -> "填写";
                case "select" -> "选择";
                case "press" -> "按下";
                case "reload" -> "刷新页面";
                case "expect_visible" -> "确认可见";
                case "expect_hidden" -> "确认不可见";
                case "expect_text" -> "核对文字";
                case "expect_value" -> "核对输入值";
                default -> throw new IllegalArgumentException("未知验收操作");
            };
            if (!needsTarget()) return verb;
            return verb + "「" + target + "」" + (value == null ? "" : " → " + value);
        }
    }

    public String inspect(Map<String, String> files) {
        return browser.inIsolatedDraft(files, page -> {
            String structure = page.locator("body").ariaSnapshot(new Locator.AriaSnapshotOptions().setTimeout(3_000));
            Object controls = page.evaluate("""
                    () => Array.from(document.querySelectorAll('input, select, textarea, button, output, [role], [id]'))
                      .filter(el => el.getClientRects().length > 0).slice(0, 60).map(el => ({
                        tag: el.tagName,
                        id: (el.id || '').slice(0, 100),
                        ariaLabel: (el.getAttribute('aria-label') || '').trim().slice(0, 90),
                        placeholder: (el.getAttribute('placeholder') || '').trim().slice(0, 90),
                        associatedLabel: (Array.from(document.querySelectorAll('label')).find(label =>
                          (el.id && label.htmlFor === el.id) || label.contains(el))?.textContent || '')
                          .trim().slice(0, 90),
                        text: (el.textContent || '').trim().slice(0, 90)
                      }))
                    """);
            return clip(structure, 3500) + "\n" + clip(json.writeValueAsString(controls), 3500);
        });
    }

    public AcceptanceReport run(Map<String, String> files, List<Scenario> scenarios, BooleanSupplier canceled) {
        long deadline = System.nanoTime() + Duration.ofSeconds(22).toNanos();
        List<Check> checks = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            if (canceled.getAsBoolean()) throw new TaskCanceledException();
            if (scenario.steps().isEmpty()) {
                checks.add(new Check(scenario.requirement(), Status.UNVERIFIED, List.of(), scenario.unverified()));
            } else if (System.nanoTime() >= deadline) {
                checks.add(new Check(scenario.requirement(), Status.UNVERIFIED, List.of(), "浏览器验收时间已用完"));
            } else {
                try {
                    checks.add(browser.inIsolatedDraft(files, page -> runScenario(page, scenario, canceled, deadline)));
                } catch (PlaywrightException | IllegalStateException ex) {
                    checks.add(new Check(scenario.requirement(), Status.UNVERIFIED, List.of(), "浏览器未能打开验收草稿"));
                }
            }
        }
        if (System.nanoTime() < deadline) {
            try {
                checks.add(browser.inIsolatedDraft(files, page -> {
                    page.setViewportSize(390, 844);
                    boolean overflow = Boolean.TRUE.equals(page.evaluate("document.documentElement.scrollWidth > innerWidth"));
                    return new Check("手机宽度下页面可完整显示", overflow ? Status.FAILED : Status.PASSED,
                            List.of("切换到 390 像素宽，测量页面横向溢出"), overflow ? "页面出现横向滚动" : "页面无横向溢出");
                }));
            } catch (PlaywrightException | IllegalStateException ex) {
                checks.add(new Check("手机宽度下页面可完整显示", Status.UNVERIFIED, List.of(), "浏览器未能打开验收草稿"));
            }
        } else {
            checks.add(new Check("手机宽度下页面可完整显示", Status.UNVERIFIED, List.of(), "浏览器验收时间已用完"));
        }
        return new AcceptanceReport(List.copyOf(checks));
    }

    private Check runScenario(Page page, Scenario scenario, BooleanSupplier canceled, long deadline) {
        List<String> performed = new ArrayList<>();
        for (Step step : scenario.steps()) {
            if (canceled.getAsBoolean()) throw new TaskCanceledException();
            if (System.nanoTime() >= deadline) {
                return new Check(scenario.requirement(), Status.UNVERIFIED, performed, "浏览器验收时间已用完");
            }
            try {
                perform(page, step);
                performed.add(step.description());
            } catch (AssertionError | PlaywrightException ex) {
                String detail = step.assertion() ? "未观察到预期结果" : "未能完成操作";
                return new Check(scenario.requirement(), Status.FAILED, performed,
                        detail + " · " + step.description());
            }
        }
        return new Check(scenario.requirement(), Status.PASSED, performed, "浏览器观察到预期结果");
    }

    private void perform(Page page, Step step) {
        if ("reload".equals(step.action())) {
            page.reload(new Page.ReloadOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            return;
        }
        Locator target = locator(page, step);
        switch (step.action()) {
            case "click" -> target.click();
            case "fill" -> target.fill(step.value());
            case "select" -> target.selectOption(new com.microsoft.playwright.options.SelectOption().setLabel(step.value()));
            case "press" -> target.press(step.value());
            case "expect_visible" -> assertThat(target).isVisible(new com.microsoft.playwright.assertions.LocatorAssertions.IsVisibleOptions().setTimeout(STEP_TIMEOUT));
            case "expect_hidden" -> assertThat(target).isHidden(new com.microsoft.playwright.assertions.LocatorAssertions.IsHiddenOptions().setTimeout(STEP_TIMEOUT));
            case "expect_text" -> {
                assertThat(target).isVisible(new com.microsoft.playwright.assertions.LocatorAssertions.IsVisibleOptions().setTimeout(STEP_TIMEOUT));
                assertThat(target).hasText(step.value(), new com.microsoft.playwright.assertions.LocatorAssertions.HasTextOptions().setTimeout(STEP_TIMEOUT));
            }
            case "expect_value" -> {
                assertThat(target).isVisible(new com.microsoft.playwright.assertions.LocatorAssertions.IsVisibleOptions().setTimeout(STEP_TIMEOUT));
                assertThat(target).hasValue(step.value(), new com.microsoft.playwright.assertions.LocatorAssertions.HasValueOptions().setTimeout(STEP_TIMEOUT));
            }
            default -> throw new IllegalArgumentException("未知验收操作");
        }
    }

    Locator locator(Page page, Step step) {
        Locator primary = switch (step.by()) {
            case "id" -> page.locator("[id='" + step.target() + "']");
            case "label" -> page.getByLabel(step.target(), new Page.GetByLabelOptions().setExact(true));
            case "placeholder" -> page.getByPlaceholder(step.target(), new Page.GetByPlaceholderOptions().setExact(true));
            case "text" -> page.getByText(step.target(), new Page.GetByTextOptions().setExact(true));
            default -> throw new IllegalArgumentException("未知元素查找方式");
        };
        if (!"placeholder".equals(step.by()) || primary.count() == 1) {
            if ("text".equals(step.by()) && "click".equals(step.action()) && primary.count() != 1) {
                Locator button = page.getByRole(AriaRole.BUTTON,
                        new Page.GetByRoleOptions().setName(step.target()).setExact(true));
                if (button.count() == 1) {
                    return button;
                }
            }
            return primary;
        }
        Locator labelled = page.getByLabel(step.target(), new Page.GetByLabelOptions().setExact(true));
        if (labelled.count() == 1) {
            return labelled;
        }
        // 模型有时会把页面上可见的提示文字误认为真实 placeholder。只有一个可见表单控件时才允许回退，避免误填别的字段。
        Locator uniqueControl = page.locator("input:visible, textarea:visible, select:visible");
        return uniqueControl.count() == 1 ? uniqueControl : primary;
    }

    public List<Scenario> parse(String content, String request) {
        var root = json.readTree(com.onetoall.generation.protocol.ModelJson.object(content));
        var entries = root.path("checks");
        if (!entries.isArray() || entries.isEmpty() || entries.size() > MAX_SCENARIOS) {
            throw new IllegalArgumentException("验收项数量无效");
        }
        List<Scenario> scenarios = new ArrayList<>();
        for (var entry : entries) {
            String requirement = entry.path("requirement").asString("").trim();
            if (requirement.isBlank() || !request.contains(requirement)) continue;
            String reason = entry.path("unverified").asString("");
            var steps = entry.path("steps");
            List<Step> valid = new ArrayList<>();
            boolean invalid = !steps.isArray() || steps.size() > MAX_STEPS;
            if (steps.isArray() && steps.size() <= MAX_STEPS) {
                for (var node : steps) {
                    Step step = new Step(node.path("action").asString(""), node.path("by").asString(""),
                            node.path("target").asString(""), node.path("value").stringValue(null));
                    if (!validStep(step)) {
                        valid.clear();
                        invalid = true;
                        reason = "验收计划包含无法执行的操作";
                        break;
                    }
                    valid.add(step);
                }
            }
            if (!valid.isEmpty() && (!valid.getLast().assertion()
                    || valid.stream().noneMatch(step -> step.assertion() && !"expect_hidden".equals(step.action())))) {
                valid.clear();
                invalid = true;
                reason = "验收计划缺少可观察的正向结果";
            }
            if (!valid.isEmpty() && callsForRepetition(requirement) && !observesRepeatedResult(valid)) {
                valid.clear();
                invalid = true;
                reason = "需要在同一验收会话中操作并核对两次";
            }
            if (!valid.isEmpty() && requiresDerivedSetup(requirement) && !hasActionBeforePositiveAssertion(valid)) {
                valid.clear();
                invalid = true;
                reason = "动态结果需要先执行产生数据的操作，再核对结果";
            }
            if (!valid.isEmpty() && requestsInputLabel(requirement) && valid.stream().noneMatch(
                    step -> "expect_visible".equals(step.action()) && "label".equals(step.by())
                            && requirement.contains(step.target()))) {
                valid.clear();
                invalid = true;
                reason = "输入框标签需要按用户指定的可访问名称核对";
            }
            scenarios.add(new Scenario(clip(requirement, 180),
                    reason.isBlank() ? "当前无法自动验证" : clip(reason, 180), List.copyOf(valid), invalid));
        }
        if (scenarios.isEmpty()) throw new IllegalArgumentException("验收计划没有引用用户的明确要求");
        return List.copyOf(scenarios);
    }

    private boolean validStep(Step step) {
        if ("reload".equals(step.action())) return true;
        if (step.target().isBlank() || step.target().length() > 150) return false;
        if ("id".equals(step.by())) {
            if (!step.target().matches("[A-Za-z0-9_-]+")) return false;
        } else if (!Set.of("text", "label", "placeholder").contains(step.by())) return false;
        return switch (step.action()) {
            case "click", "expect_visible", "expect_hidden" -> step.value() == null;
            case "fill", "select", "expect_value" -> step.value() != null && step.value().length() <= 180;
            case "expect_text" -> !"placeholder".equals(step.by()) && step.value() != null && step.value().length() <= 180;
            case "press" -> step.value() != null && KEYS.contains(step.value());
            default -> false;
        };
    }

    private static boolean requestsInputLabel(String requirement) {
        return requirement.contains("输入框") && requirement.contains("标签叫");
    }

    private static boolean callsForRepetition(String requirement) {
        String phrase = requirement.toLowerCase(Locale.ROOT);
        return phrase.contains("再次") || phrase.contains("再点") || phrase.contains("再算")
                || phrase.contains("again") || phrase.contains("second time");
    }

    private static boolean requiresDerivedSetup(String requirement) {
        return requirement.contains("每行") || requirement.contains("新增") || requirement.contains("登记后")
                || requirement.contains("归还后") || requirement.contains("输入后") || requirement.contains("刷新后")
                || requirement.contains("加一行");
    }

    private static boolean hasActionBeforePositiveAssertion(List<Step> steps) {
        boolean acted = false;
        for (Step step : steps) {
            if (!step.assertion()) {
                acted = true;
            } else if (acted && !"expect_hidden".equals(step.action())) {
                return true;
            }
        }
        return false;
    }

    private static boolean observesRepeatedResult(List<Step> steps) {
        int observations = 0;
        boolean actionSinceObservation = false;
        for (Step step : steps) {
            if (!step.assertion()) {
                actionSinceObservation = true;
            } else if (actionSinceObservation && !"expect_hidden".equals(step.action())) {
                observations++;
                actionSinceObservation = false;
            }
        }
        return observations >= 2;
    }

    private static String clip(String text, int limit) {
        return text.substring(0, Math.min(text.length(), limit));
    }
}
