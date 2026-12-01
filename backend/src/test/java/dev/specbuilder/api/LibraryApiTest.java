package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The shared library: copying items into projects, adding project items to it, and where each is used. */
class LibraryApiTest extends ApiTestSupport {

    private String library() {
        return get("/api/library").expect(200).json().get("projectId").asString();
    }

    private static String unique(String base) {
        return base + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    }

    @Test
    void projectsCopyObjectsWithWhatTheyHoldAndTheirErrorCodes() {
        String lib = library();
        String code = unique("LIB-");
        String money = unique("Money");
        String order = unique("Order");
        String codeId = post("/api/projects/" + lib + "/error-codes", map("code", code, "message", "Bad amount " + code, "category", "VALIDATION")).expect(201).id();
        String moneyId = post("/api/projects/" + lib + "/payloads", map("name", money, "role", "OBJECT", "fields", List.of(
                field("value", "DECIMAL", "errorCodeIds", List.of(codeId)), field("currency", "STRING")))).expect(201).id();
        String orderId = post("/api/projects/" + lib + "/payloads", map("name", order, "role", "OBJECT", "fields", List.of(
                field("id", "UUID"), ref("total", moneyId)))).expect(201).id();

        String p = newProject();
        JsonNode result = post("/api/projects/" + p + "/library/use", map("objectIds", List.of(orderId))).expect(200).json();
        assertThat(texts(result.get("created"), null)).containsExactlyInAnyOrder(code, money, order);

        JsonNode payloads = get("/api/projects/" + p + "/payloads").json();
        JsonNode copyOrder = null, copyMoney = null;
        for (JsonNode n : payloads) {
            if (n.get("name").asString().equals(order)) copyOrder = n;
            if (n.get("name").asString().equals(money)) copyMoney = n;
        }
        assertThat(copyOrder.get("libraryId").asString()).isEqualTo(orderId);
        assertThat(copyOrder.at("/fields/1/refPayloadId").asString()).as("points at the project's own copy").isEqualTo(copyMoney.get("id").asString());
        String projectCode = get("/api/projects/" + p + "/error-codes").json().get(0).get("id").asString();
        assertThat(copyMoney.at("/fields/0/errorCodeIds/0").asString()).isEqualTo(projectCode);

        // The library knows where each item is used.
        JsonNode usage = get("/api/library").json().get("usage");
        boolean found = false;
        for (JsonNode u : usage) {
            if (u.get("libraryId").asString().equals(orderId)) {
                found = true;
                assertThat(u.at("/projects/0/id").asString()).isEqualTo(p);
            }
        }
        assertThat(found).isTrue();

        // Using it again reuses what is there; deleting the library item unlinks the copies.
        JsonNode again = post("/api/projects/" + p + "/library/use", map("objectIds", List.of(orderId))).expect(200).json();
        assertThat(again.get("created").size()).isZero();
        assertThat(texts(again.get("reused"), null)).contains(order, money, code);
        delete("/api/projects/" + lib + "/payloads/" + orderId).expect(204);
        assertThat(get("/api/projects/" + p + "/payloads/" + copyOrder.get("id").asString()).json().get("libraryId").isNull()).isTrue();
    }

    @Test
    void aDifferentItemWithTheSameNameIsCopiedUnderANumberedName() {
        String lib = library();
        String name = unique("Address");
        String libAddress = post("/api/projects/" + lib + "/payloads", map("name", name, "role", "OBJECT", "fields", List.of(field("street", "STRING")))).expect(201).id();
        String p = newProject();
        payload(p, name, field("line1", "STRING"));
        JsonNode result = post("/api/projects/" + p + "/library/use", map("objectIds", List.of(libAddress))).expect(200).json();
        assertThat(result.at("/renamed/0").asString()).startsWith(name + " → " + name + "2");
    }

    @Test
    void projectItemsAreAddedToTheLibraryAndTheSameItemIsMergedNotRepeated() {
        String lib = library();
        String field = "fld" + UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        String a = newProject();
        String b = newProject();
        String fa = post("/api/projects/" + a + "/field-definitions", map("name", field, "type", "STRING", "maxLength", 7)).expect(201).id();
        String fb = post("/api/projects/" + b + "/field-definitions", map("name", field, "type", "STRING", "maxLength", 7)).expect(201).id();

        JsonNode first = post("/api/projects/" + a + "/library/publish", map("fieldIds", List.of(fa))).expect(200).json();
        assertThat(texts(first.get("created"), null)).containsExactly(field);
        JsonNode second = post("/api/projects/" + b + "/library/publish", map("fieldIds", List.of(fb))).expect(200).json();
        assertThat(texts(second.get("reused"), null)).containsExactly(field);

        String libId = get("/api/projects/" + a + "/field-definitions/" + fa).json().get("libraryId").asString();
        assertThat(get("/api/projects/" + b + "/field-definitions/" + fb).json().get("libraryId").asString()).isEqualTo(libId);
        long inLibrary = 0;
        for (JsonNode d : get("/api/projects/" + lib + "/field-definitions").json()) {
            if (d.at("/field/name").asString().equals(field)) inLibrary++;
        }
        assertThat(inLibrary).isEqualTo(1);
    }

    @Test
    void theLibraryIsNotAProject() {
        String lib = library();
        assertThat(get("/api/projects").json().findValuesAsString("id")).doesNotContain(lib);
        assertThat(get("/api/reports/projects").json().get("projects").findValuesAsString("id")).doesNotContain(lib);
        delete("/api/projects/" + lib).expect(400);
        put("/api/projects/" + lib, project("Renamed", false)).expect(400);
        assertThat(get("/api/projects/" + lib).json().get("library").asBoolean()).isTrue();
        post("/api/projects/" + lib + "/library/use", map("objectIds", List.of())).expect(400);
    }
}
