package dev.specbuilder.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** Application and repository on endpoints: picked from lists admins maintain. */
class EndpointAssignmentApiTest extends ApiTestSupport {

    static String unique(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 6);
    }

    String endpoint(String p, String name, Object application, Object repository) {
        String order = payload(p, "Order" + name, field(name + "Id", "STRING"));
        Map<String, Object> body = rest(name, "POST", "/" + name, order, order);
        body.put("application", application);
        body.put("repository", repository);
        return post("/api/projects/" + p + "/endpoints", body).expect(201).id();
    }

    @Test
    void anEndpointHasOneApplicationAndOneRepositoryFromTheLists() {
        String app = unique("Payments Hub ");
        String repo = unique("payments/card-api-");
        post("/api/reference-data/application", map("code", app, "label", "Card payments")).expect(201);
        post("/api/reference-data/repositories", map("code", repo)).expect(201);
        assertThat(texts(get("/api/reference-data").json().get("applications"), "code")).contains(app);

        String p = newProject();
        String api = "/api/projects/" + p + "/endpoints/";
        String id = endpoint(p, "pay", app, repo);
        JsonNode e = get(api + id).json();
        assertThat(e.get("application").asString()).isEqualTo(app);
        assertThat(e.get("repository").asString()).isEqualTo(repo);

        // Not in the lists: refused.
        String order = payload(p, "Other", field("otherId", "STRING"));
        Map<String, Object> bad = rest("other", "POST", "/other", order, order);
        bad.put("application", "Nope");
        bad.put("repository", "nope/nope");
        assertThat(post("/api/projects/" + p + "/endpoints", bad).expect(400).errorFields()).contains("application", "repository");

        // Left out on a change: kept. Empty: cleared.
        Map<String, Object> change = rest("pay", "POST", "/pay", null, null);
        put(api + id, change).expect(200);
        assertThat(get(api + id).json().get("application").asString()).isEqualTo(app);
        change.put("repository", "");
        put(api + id, change).expect(200);
        assertThat(get(api + id).json().get("repository").isNull()).isTrue();

        // A copy keeps them.
        String copy = post(api + id + "/duplicate", null).expect(201).id();
        assertThat(get(api + copy).json().get("application").asString()).isEqualTo(app);
    }

    @Test
    void renamingRetiringAndDeletingValues() {
        String app = unique("Lending ");
        String appId = post("/api/reference-data/application", map("code", app)).expect(201).id();
        String p = newProject();
        String id = endpoint(p, "loan", app, null);
        assertThat(get("/api/reference-data").json().get("applications").findValues("usedBy").stream()
                .anyMatch(n -> n.asInt() >= 1)).isTrue();

        delete("/api/reference-data/application/" + appId).expect(400);
        put("/api/reference-data/application/" + appId, map("code", app, "active", false)).expect(200);
        // Kept where it is, but not picked anew.
        Map<String, Object> keep = rest("loan", "POST", "/loan", null, null);
        keep.put("application", app);
        put("/api/projects/" + p + "/endpoints/" + id, keep).expect(200);
        String order = payload(p, "Loan2", field("loan2Id", "STRING"));
        Map<String, Object> fresh = rest("loan2", "POST", "/loan2", order, order);
        fresh.put("application", app);
        assertThat(post("/api/projects/" + p + "/endpoints", fresh).expect(400).errorsFor("application")).anyMatch(m -> m.contains("retired"));

        String renamed = unique("Lending Core ");
        put("/api/reference-data/applications/" + appId, map("code", renamed, "active", true)).expect(200);
        assertThat(get("/api/projects/" + p + "/endpoints/" + id).json().get("application").asString()).isEqualTo(renamed);
    }

    @Test
    void aRepositoryBelongsToAnApplication() {
        String cards = unique("Cards "), loans = unique("Loans ");
        String cardsId = post("/api/reference-data/application", map("code", cards)).expect(201).id();
        post("/api/reference-data/application", map("code", loans)).expect(201);
        String repo = unique("cards/api-");
        String repoId = post("/api/reference-data/repository", map("code", repo, "application", cards)).expect(201).id();
        assertThat(post("/api/reference-data/repository", map("code", unique("x/y-"), "application", "Nope")).expect(400).errorFields()).contains("application");
        JsonNode listed = null;
        for (JsonNode r : get("/api/reference-data").json().get("repositories")) if (r.get("code").asString().equals(repo)) listed = r;
        assertThat(listed.get("application").asString()).isEqualTo(cards);

        String p = newProject();
        String api = "/api/projects/" + p + "/endpoints/";
        // The repository alone brings its application; another application with it is refused.
        String id = endpoint(p, "charge", null, repo);
        assertThat(get(api + id).json().get("application").asString()).isEqualTo(cards);
        String order = payload(p, "Other2", field("other2Id", "STRING"));
        Map<String, Object> wrong = rest("loanCharge", "POST", "/loan-charge", order, order);
        wrong.put("application", loans);
        wrong.put("repository", repo);
        assertThat(post("/api/projects/" + p + "/endpoints", wrong).expect(400).errorsFor("repository")).anyMatch(m -> m.contains("belongs to the application " + cards));

        // Renaming the application keeps its repositories with it; it can't be deleted while it has them.
        String renamed = unique("Card Platform ");
        put("/api/reference-data/application/" + cardsId, map("code", renamed)).expect(200);
        for (JsonNode r : get("/api/reference-data").json().get("repositories")) {
            if (r.get("code").asString().equals(repo)) assertThat(r.get("application").asString()).isEqualTo(renamed);
        }
        assertThat(delete("/api/reference-data/application/" + cardsId).expect(400).errorsFor("code")).anyMatch(m -> m.contains(repo));
        // Left out on a change, the application stays; empty, it goes.
        put("/api/reference-data/repository/" + repoId, map("code", repo, "label", "Card API")).expect(200);
        put("/api/reference-data/repository/" + repoId, map("code", repo, "application", "")).expect(200);
    }

    @Test
    void theyTravelInTheProjectExport() {
        String app = unique("Wealth ");
        String repo = unique("wealth/api-");
        post("/api/reference-data/application", map("code", app)).expect(201);
        post("/api/reference-data/repository", map("code", repo)).expect(201);
        String p = newProject();
        endpoint(p, "invest", app, repo);
        JsonNode export = get("/api/projects/" + p + "/export").json();
        JsonNode e = export.get("endpoints").get(0);
        assertThat(e.get("application").asString()).isEqualTo(app);
        assertThat(e.get("repository").asString()).isEqualTo(repo);
        String copy = post("/api/projects/import", export).expect(201).json().get("project").get("id").asString();
        track(copy);
        assertThat(get("/api/projects/" + copy + "/endpoints").json().get(0).get("repository").asString()).isEqualTo(repo);
    }
}
