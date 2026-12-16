package co.timefiber.corra.examples;

// snippet-start:dbaas-create
import co.timefiber.corra.services.dbaas.DbaasClient;
import co.timefiber.corra.services.dbaas.model.CreateDatabaseResponse;
import co.timefiber.corra.services.dbaas.model.GetDatabaseResponse;
import java.time.Duration;

public class CreateDatabaseExample {
    public static void main(String[] args) {
        // CORRA_ORGANISATION_ID (or organisationId(...) on the builder) names your organisation.
        try (DbaasClient db = DbaasClient.create()) {
            run(db);
        }
    }

    static void run(DbaasClient db) {
        CreateDatabaseResponse accepted = db.createDatabase(r -> r
            .projectId("0b6f3c2e-8a14-4d7b-9e21-6c5a4f3d2e10")
            .environmentId("9e2d4c6b-1a3f-4b8e-8d70-3f5e2a1c0b98")
            .name("loans-reporting")
            .engine("postgresql").version("17")
            .instanceTypeId("general-2")
            .storage(s -> s.sizeGib(100L)));

        if ("pending_approval".equals(accepted.statusAsString())) {
            // An approval policy needs people to approve it first.
            db.waiter().waitUntilApprovalExecuted(r -> r.approvalId(accepted.approvalRequest().id()),
                                                  c -> c.maxWait(Duration.ofDays(7)));
        } else {
            db.waiter().waitUntilOperationCompleted(r -> r.operationId(accepted.operation().id()),
                                                    c -> c.maxWait(Duration.ofHours(1)));
        }

        GetDatabaseResponse ready = db.waiter()
            .waitUntilDatabaseAvailable(r -> r.databaseId(accepted.resource().id()))
            .matched().response().orElseThrow();
        System.out.println(ready.name() + " is " + ready.status());
    }
}
// snippet-end:dbaas-create
