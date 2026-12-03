package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Flows: one sequence diagram across several APIs. */
class FlowApiTest extends ApiTestSupport {

    String sgqr() throws Exception {
        JsonNode example = JSON.readTree(Files.readString(Path.of("../examples/sgqr-paynow-payments.specbuilder.json")));
        String id = post("/api/projects/import?name=" + "SGQR flow test " + UUID.randomUUID(), example).expect(201).json().get("project").get("id").asString();
        track(id);
        return id;
    }

    Map<String, String> endpointIds(String p) {
        Map<String, String> out = new HashMap<>();
        get("/api/projects/" + p + "/endpoints").json().forEach(e -> out.put(e.get("name").asString(), e.get("id").asString()));
        return out;
    }

    static Map<String, Object> step(String endpointId, String actor) {
        return map("endpointId", endpointId, "actor", actor);
    }

    @Test
    void theQrPaymentFlowLinksEveryApiInOneSequenceDiagram() throws Exception {
        String p = sgqr();
        Map<String, String> e = endpointIds(p);
        JsonNode flow = post("/api/projects/" + p + "/flows", map("name", "Pay by QR", "description", "From issuing a QR code to the merchant being told",
                "steps", List.of(step(e.get("createQrCode"), "Merchant"), step(e.get("getQrCode"), "Customer app"),
                        step(e.get("initiatePayment"), "Customer app"), step(e.get("paymentInitiated"), "FAST"),
                        step(e.get("handleSettlement"), "FAST"), step(e.get("paymentCompleted"), "Merchant"),
                        step(e.get("getPayment"), "Customer app")))).expect(201).json();
        assertThat(flow.get("diagramId").asString()).isEqualTo("flow-pay-by-qr");
        assertThat(flow.get("steps").get(1).get("route").asString()).isEqualTo("GET /qr-codes/{qrId}");

        JsonNode diagrams = get("/api/projects/" + p + "/diagrams").expect(200).json();
        JsonNode d = null;
        for (JsonNode x : diagrams.get("diagrams")) if (x.get("id").asString().equals("flow-pay-by-qr")) d = x;
        assertThat(d).isNotNull();
        assertThat(d.get("kind").asString()).isEqualTo("FLOW");
        String mermaid = d.get("mermaid").asString();
        assertThat(mermaid).contains("actor", "as Merchant", "as Customer app", "as FAST", "POST /qr-codes", "1. createQrCode",
                "7. getPayment", "rect ", "fast.settlement.results");
        // Every step's band opens with its note, in order.
        assertThat(mermaid.indexOf("3. initiatePayment")).isLessThan(mermaid.indexOf("5. handleSettlement"));
        // The diagram is valid PlantUML too.
        diagrams.get("problems").forEach(pr -> assertThat(pr.toString()).doesNotContain("flow-pay-by-qr"));
        assertThat(d.get("plantuml").asString()).contains("group 1. createQrCode");

        // Calls between parties only: no checks or mappings, still every API and party.
        Map<String, Object> calls = new HashMap<>(Map.of("name", "Pay by QR", "detail", "CALLS"));
        calls.put("steps", texts(flow.get("steps"), "endpointId").stream().map(id -> step(id, null)).toList());
        put("/api/projects/" + p + "/flows/" + flow.get("id").asString(), map("name", "Pay by QR", "detail", "CALLS",
                "steps", List.of(step(e.get("createQrCode"), "Merchant"), step(e.get("initiatePayment"), "Customer app"),
                        step(e.get("handleSettlement"), "FAST")))).expect(200);
        String brief = null;
        JsonNode again = get("/api/projects/" + p + "/diagrams").json();
        for (JsonNode x : again.get("diagrams")) if (x.get("id").asString().equals("flow-pay-by-qr")) brief = x.get("mermaid").asString();
        assertThat(brief).contains("POST /qr-codes", "POST /fast/credit-transfers", "PaymentCompletedEvent").doesNotContain("checks", "break", "Note over svc");
        again.get("problems").forEach(pr -> assertThat(pr.toString()).doesNotContain("flow-pay-by-qr"));
    }

    @Test
    void theSgqrExampleComesWithItsQrPaymentJourney() throws Exception {
        String p = sgqr();
        assertThat(texts(get("/api/projects/" + p + "/flows").json(), "name")).containsExactly("QR payment journey", "QR payment journey (overview)");
        JsonNode diagrams = get("/api/projects/" + p + "/diagrams").json();
        List<String> ids = texts(diagrams.get("diagrams"), "id");
        assertThat(ids).contains("flow-qr-payment-journey", "flow-qr-payment-journey-overview");
        assertThat(diagrams.get("problems").toString()).doesNotContain("flow-");
        for (JsonNode d : diagrams.get("diagrams")) {
            if (d.get("id").asString().startsWith("flow-qr")) {
                assertThat(d.get("mermaid").asString()).contains("as Merchant", "as Customer app", "as FAST", "7. getPayment",
                        "The customer scans the code");
                if (d.get("id").asString().endsWith("overview")) {
                    assertThat(d.get("mermaid").asString()).doesNotContain(".DLT", "checks");
                } else {
                    assertThat(d.get("mermaid").asString()).contains(".DLT");
                }
            }
        }
    }

    @Test
    void aFlowFromACapabilityTakesEveryApiBelowItAndPutsAMessageAfterItsPublisher() {
        String p = newProject();
        String api = "/api/projects/" + p;
        String order = payload(p, "Order", field("orderId", "STRING"));
        String event = payload(p, "OrderPlaced", field("placedId", "STRING"));
        String place = post(api + "/endpoints", rest("placeOrder", "POST", "/orders", order, order)).expect(201).id();
        post(api + "/endpoints/" + place + "/rules", rule("PUBLISH_EVENT", "Announce", map("destination", "orders.placed", "protocol", "KAFKA",
                "eventPayloadId", event))).expect(201);
        String placed = post(api + "/endpoints", async("orderPlaced", "orders.placed", "SEND", event)).expect(201).id();
        String read = post(api + "/endpoints", rest("getOrder", "GET", "/orders/{orderId}", null, order, param("orderId", "PATH", "STRING"))).expect(201).id();
        String l1 = post(api + "/capabilities", map("name", "Ordering")).expect(201).id();
        String a = post(api + "/capabilities", map("name", "Events", "parentId", l1)).expect(201).id();
        String b = post(api + "/capabilities", map("name", "Orders", "parentId", l1)).expect(201).id();
        put(api + "/capabilities/" + a + "/apis", map("ids", List.of(placed))).expect(200);
        put(api + "/capabilities/" + b + "/apis", map("ids", List.of(place, read))).expect(200);

        JsonNode flow = post(api + "/flows/from-capability", map("capabilityId", l1)).expect(201).json();
        assertThat(flow.get("name").asString()).isEqualTo("Ordering");
        assertThat(texts(flow.get("steps"), "endpointName")).containsExactly("placeOrder", "orderPlaced", "getOrder");
        assertThat(texts(flow.get("steps"), "actor")).containsExactly("Client", "Subscribers", "Client");
        assertThat(post(api + "/flows/from-capability", map("capabilityId", l1)).expect(201).json().get("name").asString()).isEqualTo("Ordering 2");

        // The event goes to the broker once: published by placeOrder, delivered by the orderPlaced step.
        String mermaid = null;
        for (JsonNode d : get(api + "/diagrams").json().get("diagrams")) {
            if (d.get("id").asString().equals(flow.get("diagramId").asString())) mermaid = d.get("mermaid").asString();
        }
        assertThat(java.util.regex.Pattern.compile("svc\\d+-\\)q\\d+: OrderPlaced").matcher(mermaid).results().count()).isEqualTo(1);
        assertThat(mermaid).containsPattern("q\\d+-\\)a\\d+: OrderPlaced").contains("as Subscribers");
    }

    @Test
    void flowsAreCheckedTravelInTheExportAndLoseStepsWhoseApiIsDeleted() {
        String p = newProject();
        String api = "/api/projects/" + p;
        String order = payload(p, "Order", field("orderId", "STRING"));
        String one = post(api + "/endpoints", rest("one", "POST", "/one", order, order)).expect(201).id();
        String two = post(api + "/endpoints", rest("two", "POST", "/two", order, order)).expect(201).id();
        assertThat(post(api + "/flows", map("name", "Empty", "steps", List.of())).expect(400).errorFields()).contains("steps");
        assertThat(post(api + "/flows", map("name", "Bad", "steps", List.of(step(UUID.randomUUID().toString(), null)))).expect(400)
                .errorFields()).contains("steps[0].endpointId");
        String id = post(api + "/flows", map("name", "Both", "steps", List.of(step(one, "Shop"), step(two, null)))).expect(201).id();
        post(api + "/flows", map("name", "both", "steps", List.of(step(one, null)))).expect(400);

        JsonNode export = get(api + "/export").json();
        assertThat(export.get("flows").get(0).get("steps").get(0).get("endpoint").asString()).isEqualTo("one");
        String copy = post("/api/projects/import", export).expect(201).json().get("project").get("id").asString();
        track(copy);
        assertThat(texts(get("/api/projects/" + copy + "/flows").json().get(0).get("steps"), "actor")).containsExactly("Shop", "");

        delete(api + "/endpoints/" + two).expect(204);
        assertThat(get(api + "/flows/" + id).json().get("steps").size()).isEqualTo(1);
    }
}
