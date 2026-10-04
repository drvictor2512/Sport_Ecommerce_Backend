package backend.tools;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClients;
import io.github.cdimascio.dotenv.Dotenv;
import java.util.concurrent.TimeUnit;

/** Run manually from the packaged jar, never during API startup. */
public final class SchemaTool {
    private SchemaTool() {}

    public static void main(String[] args) {
        boolean apply = args.length == 2 && args[0].equals("apply") && args[1].equals("--confirm");
        if (!apply && !(args.length == 1 && args[0].equals("audit"))) {
            throw new IllegalArgumentException("Usage: SchemaTool audit | apply --confirm. Stop API/writers and back up before apply");
        }
        String uri = System.getenv("MONGODB_URI");
        if (uri == null) uri = System.getProperty("MONGODB_URI");
        if (uri == null) uri = Dotenv.configure().ignoreIfMissing().load().get("MONGODB_URI");
        if (uri == null) throw new IllegalArgumentException("MONGODB_URI is required");
        ConnectionString connection = new ConnectionString(uri);
        if (connection.getDatabase() == null) throw new IllegalArgumentException("MONGODB_URI must name an explicit database");
        var settings = MongoClientSettings.builder().applyConnectionString(connection)
                .applyToClusterSettings(b -> b.serverSelectionTimeout(5, TimeUnit.SECONDS))
                .applyToSocketSettings(b -> b.connectTimeout(3, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS)).build();
        try (var client = MongoClients.create(settings)) {
            DataSchema schema = new DataSchema(client.getDatabase(connection.getDatabase()));
            DataSchema.Audit audit = schema.audit();
            System.out.println("Documents=" + audit.documents() + ", updatesRequired=" + audit.updatesRequired());
            audit.issues().forEach(System.out::println); // IDs only; no email, URI, password or token.
            if (!apply) {
                System.out.println("DataAuditSafe=" + audit.safe());
                // Empty/new databases may need indexes even when no document needs backfill.
                try {
                    schema.requireReady();
                    System.out.println("ApiReady=true");
                } catch (IllegalStateException e) {
                    System.out.println("ApiReady=false: " + e.getMessage());
                }
            }
            if (apply) {
                schema.apply();
                System.out.println("Canonical keys, product prices, coupon rules and indexes are ready. No documents deleted.");
            }
        }
    }
}
