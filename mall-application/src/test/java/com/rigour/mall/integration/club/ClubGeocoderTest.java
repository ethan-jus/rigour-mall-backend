package com.rigour.mall.integration.club;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.rigour.mall.web.admin.customer.AdminClubController.SaveClubRequest;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

class ClubGeocoderTest {
    private final HttpClient client = mock(HttpClient.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private static final String REGION = "河南省洛阳市洛龙区";

    @SuppressWarnings("unchecked")
    private void stub(String body) throws Exception {
        var response = (HttpResponse<String>) mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        doReturn(response).when(client).send(any(), any());
    }

    private String onlyRequest() throws Exception {
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(client, times(1)).send(request.capture(), any());
        return URLDecoder.decode(request.getValue().uri().toString(), StandardCharsets.UTF_8);
    }

    @Test
    void tiandituFormatsAndSharesOneRequestBetweenPreviewAndSave() throws Exception {
        stub("""
                {"status":"0","location":{"lon":112.450017,"lat":34.62005}}
                """);
        var service = new ClubGeocoder(json, "tianditu", "one", "two", client);
        var result = service.resolve(REGION, "洛龙区测试路 8 号");
        assertThat(result.coordCode()).isEqualTo("GEO-112.4500,34.6201@tianditu");
        assertThat(service.resolve(REGION, "测试路 8 号")).isEqualTo(result);
        assertThat(onlyRequest()).contains("https://api.tianditu.gov.cn/geocoder?", "keyWord", REGION + "测试路 8 号", "&tk=one")
                .doesNotContain("洛龙区洛龙区", "two");
    }

    @Test
    void amapRequiresAnExplicitSelectionAndParsesLongitudeFirst() throws Exception {
        stub("""
                {"status":"1","geocodes":[{"location":"112.43218,34.45678"}]}
                """);
        var service = new ClubGeocoder(json, "amap", "one", "two", client);
        assertThat(service.resolve(REGION, "测试路 1 号").coordCode()).isEqualTo("GEO-112.4322,34.4568@amap");
        assertThat(onlyRequest()).contains("https://restapi.amap.com/v3/geocode/geo?", "&key=two").doesNotContain("one");
    }

    @Test
    void missingKeyNeverEnablesAmapOrAcceptsManualCode() {
        var result = new ClubGeocoder(json, "tianditu", "", "two", client).resolve(REGION, "测试路");
        assertThat(result.coordCode()).isNull();
        assertThat(result.message()).contains("未配置");
        verifyNoInteractions(client);
        var request = json.readValue("""
                {"name":"测试","coordCode":"GEO-1,2"}
                """, SaveClubRequest.class);
        assertThat(request.coordCode()).isNull();
    }

    @Test
    void invalidResponseDoesNotRetryOnOtherVendorOrLeakKeys() throws Exception {
        stub("""
                {"status":"0","location":{"lon":181,"lat":32}}
                """);
        var service = new ClubGeocoder(json, "tianditu", "one", "two", client);
        var result = service.resolve(REGION, "测试路");
        assertThat(result.coordCode()).isNull();
        assertThat(result.message()).doesNotContain("one", "two");
        assertThat(service.resolve(REGION, "测试路")).isEqualTo(result);
        assertThat(onlyRequest()).contains("tianditu");
    }
}
