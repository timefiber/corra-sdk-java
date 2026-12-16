package co.timefiber.corra.examples;

// snippet-start:intelligence-ask
import co.timefiber.corra.services.intelligence.IntelligenceClient;
import co.timefiber.corra.services.intelligence.model.AskInsightsAgentResponse;
import co.timefiber.corra.services.intelligence.model.GetAnswerInsightsResponse;

public class AskExample {
    public static void main(String[] args) {
        // The access key's Corra Intelligence role and workspace decide what the agent may read.
        try (IntelligenceClient ai = IntelligenceClient.create()) {
            AskInsightsAgentResponse answer = ai.askInsightsAgent(r -> r
                .message("What were total loan disbursements last month, by branch?"));

            System.out.println(answer.title());
            System.out.println(answer.sql());             // the query the agent ran
            answer.charts().forEach(c -> System.out.println(c.title() + " (" + c.chartType() + ")"));

            // The narrative and follow-up questions are written in the background.
            GetAnswerInsightsResponse insights = ai.waiter()
                .waitUntilAnswerInsightsReady(r -> r.messageId(answer.messageId()))
                .matched().response().orElseThrow();
            System.out.println(insights.insights());
            insights.followUps().forEach(q -> System.out.println("- " + q));
        }
    }
}
// snippet-end:intelligence-ask
