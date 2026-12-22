package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Text in English plus Thai, Bahasa Indonesia, Malay, Chinese (Simplified) and Vietnamese: error messages, field
 * labels and descriptions, and Validate check messages. Translations are typed in; nothing is sent anywhere.
 */
class LanguagesApiTest extends ApiTestSupport {

    @Test
    void errorCodesKeepTheirMessageInEachLanguage() {
        String p = newProject();
        String codes = "/api/projects/" + p + "/error-codes";
        JsonNode created = post(codes, map("code", "PAY-001", "message", "The amount must be positive", "category", "VALIDATION",
                "translations", map("th", map("message", "จำนวนเงินต้องเป็นบวก"), "zh_cn", map("message", "金额必须为正数"),
                        "vi", map("message", "  ")))).expect(201).json();
        // zh_cn is spelled zh-CN; a blank translation is dropped; the order is fixed.
        assertThat(created.get("translations").toString()).isEqualTo("{\"th\":{\"message\":\"จำนวนเงินต้องเป็นบวก\"},\"zh-CN\":{\"message\":\"金额必须为正数\"}}");
        String id = created.get("id").asString();
        // Left out on a change: kept.
        put(codes + "/" + id, map("code", "PAY-001", "message", "The amount must be more than zero", "category", "VALIDATION")).expect(200);
        assertThat(get(codes + "/" + id).json().at("/translations/th/message").asString()).isEqualTo("จำนวนเงินต้องเป็นบวก");
        // Only the six languages, and only the message and description.
        assertThat(post(codes, map("code", "PAY-002", "message", "x", "category", "VALIDATION", "translations", map("fr", map("message", "x"))))
                .expect(400).errorsFor("translations")).anyMatch(m -> m.contains("not a language"));
        assertThat(post(codes, map("code", "PAY-003", "message", "x", "category", "VALIDATION", "translations", map("th", map("label", "x"))))
                .expect(400).errorsFor("translations.th")).anyMatch(m -> m.contains("can't be translated here"));
    }

    @Test
    void fieldsHaveALabelAndTranslationsThatStayUntilChanged() {
        String p = newProject();
        Map<String, Object> f = field("customerId", "STRING", "label", "Customer number", "description", "The bank-wide customer number",
                "translations", map("th", map("label", "หมายเลขลูกค้า"), "id", map("label", "Nomor nasabah", "description", "Nomor nasabah bank")));
        String payload = payload(p, "Customer", f);
        String url = "/api/projects/" + p + "/payloads/" + payload;
        JsonNode field = get(url).json().at("/fields/0");
        assertThat(field.get("label").asString()).isEqualTo("Customer number");
        assertThat(field.at("/translations/id/description").asString()).isEqualTo("Nomor nasabah bank");
        // A client that doesn't know about them keeps them; an empty label clears it.
        put(url, payloadBody("Customer", field("customerId", "STRING"))).expect(200);
        assertThat(get(url).json().at("/fields/0/translations/th/label").asString()).isEqualTo("หมายเลขลูกค้า");
        assertThat(get(url).json().at("/fields/0/label").asString()).isEqualTo("Customer number");
        put(url, payloadBody("Customer", field("customerId", "STRING", "label", "", "translations", map()))).expect(200);
        assertThat(get(url).json().at("/fields/0/label").isNull()).isTrue();
        assertThat(get(url).json().at("/fields/0/translations").size()).isZero();
        // The field inventory, the same way.
        JsonNode entry = post("/api/projects/" + p + "/field-definitions", field("accountNumber", "STRING", "label", "Account number",
                "translations", map("ms", map("label", "Nombor akaun")))).expect(201).json();
        assertThat(entry.at("/field/translations/ms/label").asString()).isEqualTo("Nombor akaun");
    }

    @Test
    void validateChecksKeepTheirMessageInEachLanguage() {
        String p = post("/api/projects/samples/order-service", null).expect(201).id();
        track(p);
        String base = "/api/projects/" + p;
        String endpoint = null;
        for (JsonNode e : get(base + "/endpoints").json()) if (e.get("name").asString().equals("createOrder")) endpoint = e.get("id").asString();
        Map<String, Object> check = map("field", "customerId", "kind", "REQUIRED", "message", "Choose a customer",
                "messages", map("th", "เลือกลูกค้า", "zh_CN", "请选择客户", "xx", "dropped"));
        JsonNode rule = post(base + "/endpoints/" + endpoint + "/rules", rule("VALIDATE", "Customer given", map("checks", List.of(check))))
                .expect(201).json();
        assertThat(rule.at("/config/checks/0/messages").toString()).isEqualTo("{\"th\":\"เลือกลูกค้า\",\"zh-CN\":\"请选择客户\"}");
    }
}
