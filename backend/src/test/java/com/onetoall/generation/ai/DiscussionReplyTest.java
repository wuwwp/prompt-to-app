package com.onetoall.generation.ai;

import com.onetoall.generation.dto.DiscussionVO;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class DiscussionReplyTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void generateCarriesResolvedInstructionNotJustConfirmation() {
        DiscussionReply reply = DiscussionReply.parseOrNull("""
                {"action":"generate","reply":"好的，开始做。",
                 "brief":"一个团队待办清单","instruction":"把标题改成红色"}
                """, mapper);

        assertThat(reply).isNotNull();
        assertThat(reply.action()).isEqualTo(DiscussionVO.ACTION_GENERATE);
        assertThat(reply.reply()).isEqualTo("好的，开始做。");
        assertThat(reply.brief()).isEqualTo("一个团队待办清单");
        assertThat(reply.instruction()).isEqualTo("把标题改成红色");
    }

    @Test
    void missingInstructionFallsBackToBrief() {
        DiscussionReply reply = DiscussionReply.parseOrNull(
                "{\"action\":\"generate\",\"reply\":\"好\",\"brief\":\"一个记账应用\"}", mapper);

        assertThat(reply).isNotNull();
        assertThat(reply.instruction()).isEqualTo("一个记账应用");
    }

    @Test
    void invalidJsonReturnsNullSoCallerCanAskForAFormatRepair() {
        String raw = "{\"action\":\"discuss\",\"reply\":\"比如从\"待办\"变成\"进行中\"。\"}";

        assertThat(DiscussionReply.parseOrNull(raw, mapper)).isNull();
    }

    @Test
    void plainFallbackKeepsTheTextWithoutGuessingFields() {
        DiscussionReply reply = DiscussionReply.plain("我还没想好，先聊聊");

        assertThat(reply.action()).isEqualTo(DiscussionVO.ACTION_DISCUSS);
        assertThat(reply.reply()).isEqualTo("我还没想好，先聊聊");
        assertThat(reply.instruction()).isEmpty();
    }
}
