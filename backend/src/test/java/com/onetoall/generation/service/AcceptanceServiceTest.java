package com.onetoall.generation.service;

import com.onetoall.config.RuntimeCheckProperties;
import com.onetoall.generation.agent.EditAgent;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.ai.ReasoningStage;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.queue.TaskRuntime;
import com.onetoall.generation.runtime.AcceptanceReport;
import com.onetoall.generation.runtime.BrowserAcceptance;
import com.onetoall.generation.sse.GenerationSink;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AcceptanceServiceTest {
    @Test
    void correctsAnInvalidPlanBeforeAttemptingToRepairTheApplication() {
        String request = "输入框标签叫「金额」";
        var files = Map.of("index.html", "<label>金额 <input placeholder='请输入金额'></label>");
        var browser = spy(new BrowserAcceptance(null, new ObjectMapper()));
        doReturn("textbox 金额").when(browser).inspect(files);
        var model = mock(ModelGateway.class);
        when(model.complete(anyString(), anyString(), eq(ReasoningStage.VERIFY))).thenReturn(
                new ModelGateway.ModelReply("""
                        {"checks":[{"requirement":"输入框标签叫「金额」","steps":[
                          {"action":"expect_text","by":"text","target":"请输入金额","value":"请输入金额"}
                        ]}]}
                        """, 30, 15),
                new ModelGateway.ModelReply("""
                        {"checks":[{"requirement":"输入框标签叫「金额」","steps":[
                          {"action":"expect_visible","by":"label","target":"金额"}
                        ]}]}
                        """, 20, 10));
        doAnswer(invocation -> {
            List<BrowserAcceptance.Scenario> scenarios = invocation.getArgument(1);
            assertThat(scenarios).hasSize(1);
            assertThat(scenarios.getFirst().steps().getFirst().by()).isEqualTo("label");
            return new AcceptanceReport(List.of(new AcceptanceReport.Check(request,
                    AcceptanceReport.Status.PASSED, List.of(), "")));
        }).when(browser).run(eq(files), anyList(), any());
        var tasks = mock(TaskService.class);
        var editor = mock(EditAgent.class);
        var service = new AcceptanceService(browser, model, tasks, mock(TaskRuntime.class),
                editor, null, null, null, new RuntimeCheckProperties(true, "msedge", 25, 2));
        var task = new GenerationTask();
        task.setId(7L);

        var result = service.verify(task, request, files, 0, mock(GenerationSink.class));
        assertThat(result.files()).isEqualTo(files);
        assertThat(result.promptTokens()).isEqualTo(50);
        assertThat(result.completionTokens()).isEqualTo(25);
        assertThat(result.rounds()).isZero();
        verify(model, times(2)).complete(anyString(), anyString(), eq(ReasoningStage.VERIFY));
        verify(tasks).recordAcceptance(7L, result.report());
        verifyNoInteractions(editor);
    }
}
