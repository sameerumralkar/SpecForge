package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Channel, Segment and Entity on capabilities: the admin-managed lists, picking values, retiring, renaming, export and import. */
class ClassificationApiTest extends ApiTestSupport {

    static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    static String suffix() {
        return UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
    }

    @Test
    void theListsStartWithTheBanksValues() {
        JsonNode data = get("/api/reference-data").expect(200).json();
        assertThat(texts(data.get("channels"), "code")).startsWith("PIB", "TMRW", "PBW", "WSM", "DBB", "IDB");
        assertThat(texts(data.get("segments"), "code")).contains("M", "N", "P", "Q", "T", "Z", "E", "B", "C", "J", "K");
        assertThat(texts(data.get("entities"), "code")).contains("SG", "MY", "TH", "ID", "VN");
        JsonNode m = data.get("segments").get(0);
        assertThat(m.get("code").asString()).isEqualTo("M");
        assertThat(m.get("label").asString()).isEqualTo("Business Banking Non Bor");
    }

    @Test
    void aCapabilityAtAnyLevelHoldsSeveralValuesOfEach() {
        String p = newProject();
        String api = "/api/projects/" + p;
        String l1 = post(api + "/capabilities", map("name", "Payments", "channels", List.of("PIB", "tmrw"), "segments", List.of("P", "T"),
                "entities", List.of("SG", "MY"))).expect(201).id();
        String l2 = post(api + "/capabilities", map("name", "Cards", "parentId", l1, "entities", List.of("TH"))).expect(201).id();
        JsonNode one = get(api + "/capabilities/" + l1).json();
        assertThat(texts(one.get("channels"), null)).containsExactlyInAnyOrder("PIB", "TMRW");
        assertThat(texts(one.get("segments"), null)).containsExactlyInAnyOrder("P", "T");
        assertThat(texts(get(api + "/capabilities/" + l2).json().get("entities"), null)).containsExactly("TH");

        Response bad = post(api + "/capabilities", map("name", "Bad", "channels", List.of("FAX"), "entities", List.of("XX"))).expect(400);
        assertThat(bad.errorFields()).contains("channels", "entities");

        // Left out on a change: kept. An empty list: cleared.
        put(api + "/capabilities/" + l1, map("name", "Payments")).expect(200);
        assertThat(get(api + "/capabilities/" + l1).json().get("channels").size()).isEqualTo(2);
        put(api + "/capabilities/" + l1, map("name", "Payments", "channels", List.of())).expect(200);
        assertThat(get(api + "/capabilities/" + l1).json().get("channels").size()).isZero();
    }

    @Test
    void adminsAddRetireRenameAndDeleteValues() {
        String code = "CH" + suffix();
        String id = post("/api/reference-data/channel", map("code", code, "label", "New channel")).expect(201).id();
        post("/api/reference-data/channel", map("code", code.toLowerCase(Locale.ROOT))).expect(400);
        String p = newProject();
        String api = "/api/projects/" + p;
        String cap = post(api + "/capabilities", map("name", "Onboarding", "channels", List.of(code))).expect(201).id();

        // In use: can't be deleted, but can be retired. A retired value stays where it is and can't be picked again.
        delete("/api/reference-data/channel/" + id).expect(400);
        put("/api/reference-data/channel/" + id, map("code", code, "active", false)).expect(200);
        put(api + "/capabilities/" + cap, map("name", "Onboarding", "channels", List.of(code))).expect(200);
        assertThat(post(api + "/capabilities", map("name", "Other", "channels", List.of(code))).expect(400).errorsFor("channels"))
                .anyMatch(m -> m.contains("retired"));

        // Renaming the code renames it on every capability.
        String renamed = "CR" + suffix();
        put("/api/reference-data/channels/" + id, map("code", renamed, "active", true)).expect(200);
        assertThat(texts(get(api + "/capabilities/" + cap).json().get("channels"), null)).containsExactly(renamed);

        put(api + "/capabilities/" + cap, map("name", "Onboarding", "channels", List.of())).expect(200);
        delete("/api/reference-data/channel/" + id).expect(204);
    }

    @Test
    void theValuesTravelInTheProjectExport() {
        String p = newProject();
        String api = "/api/projects/" + p;
        String l1 = post(api + "/capabilities", map("name", "Lending", "segments", List.of("B", "C"))).expect(201).id();
        post(api + "/capabilities", map("name", "Loans", "parentId", l1, "channels", List.of("DBB"), "entities", List.of("VN"))).expect(201);
        JsonNode export = get(api + "/export").expect(200).json();
        JsonNode lending = export.get("capabilities").get(0);
        assertThat(texts(lending.get("segments"), null)).containsExactly("B", "C");
        assertThat(texts(lending.get("children").get(0).get("entities"), null)).containsExactly("VN");
        String copy = post("/api/projects/import", export).expect(201).json().get("project").get("id").asString();
        track(copy);
        JsonNode caps = get("/api/projects/" + copy + "/capabilities").json();
        assertThat(texts(caps.get(1).get("channels"), null)).containsExactly("DBB");
    }

    @Test
    void capabilityImportReadsTheColumnsAndFlagsUnknownValues() {
        String p = newProject();
        String csv = """
                L1,L2,Channel,Segment,Entity
                Payments,Cards,PIB; TMRW,P,SG
                Payments,Wallets,IDB,"T, J","MY,TH"
                Payments,Cash,FAX,,
                """;
        JsonNode view = post("/api/projects/" + p + "/capability-imports", map("fileName", "map.csv", "content", b64(csv))).expect(201).json();
        Map<String, JsonNode> byName = new HashMap<>();
        view.get("nodes").forEach(n -> byName.put(n.get("name").asString(), n));
        assertThat(texts(byName.get("Cards").get("channels"), null)).containsExactly("PIB", "TMRW");
        assertThat(texts(byName.get("Wallets").get("segments"), null)).containsExactly("T", "J");
        assertThat(texts(byName.get("Wallets").get("entities"), null)).containsExactly("MY", "TH");
        assertThat(byName.get("Cash").get("findings").toString()).contains("UNKNOWN_CLASSIFICATION", "FAX");
        String base = "/api/projects/" + p + "/capability-imports/" + view.get("id").asString();
        post(base + "/apply", null).expect(400);

        // Skip the bad row, and the rest is applied with its values.
        var nodes = (tools.jackson.databind.node.ArrayNode) view.get("nodes").deepCopy();
        nodes.forEach(n -> {
            if (n.get("name").asString().equals("Cash")) ((tools.jackson.databind.node.ObjectNode) n).put("resolution", "SKIP");
        });
        put(base, map("nodes", nodes)).expect(200);
        post(base + "/apply", null).expect(200);
        JsonNode caps = get("/api/projects/" + p + "/capabilities").json();
        JsonNode wallets = null;
        for (JsonNode c : caps) if (c.get("name").asString().equals("Wallets")) wallets = c;
        assertThat(texts(wallets.get("entities"), null)).containsExactly("MY", "TH");
    }
}
