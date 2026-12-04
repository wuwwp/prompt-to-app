package com.onetoall.generation.preview;

import com.onetoall.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PreviewTokenServiceTest {

    private final PreviewTokenService service = new PreviewTokenService(properties());

    @Test
    void signedUrlContainsAWorkingToken() {
        String url = service.url(12L, 3);
        String token = url.substring(url.lastIndexOf('/', url.length() - 2) + 1, url.length() - 1);

        assertThat(url).startsWith("http://127.0.0.1:8081/preview/12/3/").endsWith("/");
        assertThat(service.verify(12L, 3, token)).isTrue();
    }

    @Test
    void tokenIsBoundToAppAndVersion() {
        String token = service.token(12L, 3);

        assertThat(service.verify(13L, 3, token)).isFalse();
        assertThat(service.verify(12L, 4, token)).isFalse();
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = service.token(12L, 3);

        assertThat(service.verify(12L, 3, token + "x")).isFalse();
        assertThat(service.verify(12L, 3, "abc")).isFalse();
        assertThat(service.verify(12L, 3, "")).isFalse();
    }

    @Test
    void latestUrlResolvesWithoutVersionNumber() {
        String url = service.latestUrl(12L);
        String token = url.substring(url.lastIndexOf('/', url.length() - 2) + 1, url.length() - 1);

        assertThat(url).startsWith("http://127.0.0.1:8081/preview/12/latest/").endsWith("/");
        assertThat(service.verifyLatest(12L, token)).isTrue();
    }

    @Test
    void latestTokenIsNotAValidVersionToken() {
        String token = service.latestToken(12L);

        assertThat(service.verify(12L, 1, token)).isFalse();
        assertThat(service.verifyLatest(13L, token)).isFalse();
    }

    private AppProperties properties() {
        return new AppProperties(
                new AppProperties.Jwt("test-secret", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2, 180),
                new AppProperties.Edit(12, 120),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy("./data/deploy-test", "http://127.0.0.1:8081"));
    }
}
