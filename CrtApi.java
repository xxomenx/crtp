package main;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public class CrtApi {
    private final HttpClient httpClient;
    private final TimeUnit timeUnit;
    private final int requestLimit;
    private final AtomicInteger requestCount;
    private final ReentrantLock lock;
    private final Condition condition;
    private long lastResetTime;
    private final ObjectMapper objectMapper;

    public CrtApi(TimeUnit timeUnit, int requestLimit) {
        this.timeUnit = timeUnit;
        this.requestLimit = requestLimit;
        this.requestCount = new AtomicInteger(0);
        this.lock = new ReentrantLock();
        this.condition = lock.newCondition();
        this.lastResetTime = System.currentTimeMillis();
        this.objectMapper = new ObjectMapper();

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public CreateDocumentResponse createDocument(CreateDocumentRequest document, String signature) {
        lock.lock();
        try {
            while (!canMakeRequest()) {
                try {
                    condition.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Request interrupted", e);
                }
            }
            requestCount.incrementAndGet();
        } finally {
            lock.unlock();
        }

        try {
            SignedRequest signedRequest = new SignedRequest(document, signature);
            String requestBody = objectMapper.writeValueAsString(signedRequest);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.честныйзнак.ру/documents/create"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer YOUR_ACCESS_TOKEN")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .timeout(Duration.ofSeconds(30))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                return objectMapper.readValue(response.body(), CreateDocumentResponse.class);
            } else {
                throw new ApiException("API request failed with status: " + response.statusCode() + ", body: " + response.body());
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to create document", e);
        } finally {
            signalAllWaiters();
        }
    }

    private boolean canMakeRequest() {
        long currentTime = System.currentTimeMillis();
        long timeWindow = timeUnit.toMillis(1);

        if (currentTime - lastResetTime >= timeWindow) {
            requestCount.set(0);
            lastResetTime = currentTime;
        }

        return requestCount.get() < requestLimit;
    }

    private void signalAllWaiters() {
        lock.lock();
        try {
            condition.signalAll();
        } finally {
            lock.unlock();
        }
    }

    public static class CreateDocumentRequest {
        @JsonProperty("document_type")
        private String documentType;

        @JsonProperty("product_name")
        private String productName;

        @JsonProperty("manufacturer_inn")
        private String manufacturerInn;

        @JsonProperty("production_date")
        private String productionDate;

        private String gtin;
        private String quantity;

        public CreateDocumentRequest() {}

        public CreateDocumentRequest(String documentType, String productName, String manufacturerInn,
                                     String productionDate, String gtin, String quantity) {
            this.documentType = documentType;
            this.productName = productName;
            this.manufacturerInn = manufacturerInn;
            this.productionDate = productionDate;
            this.gtin = gtin;
            this.quantity = quantity;
        }

        public String getDocumentType() { return documentType; }
        public void setDocumentType(String documentType) { this.documentType = documentType; }

        public String getProductName() { return productName; }
        public void setProductName(String productName) { this.productName = productName; }

        public String getManufacturerInn() { return manufacturerInn; }
        public void setManufacturerInn(String manufacturerInn) { this.manufacturerInn = manufacturerInn; }

        public String getProductionDate() { return productionDate; }
        public void setProductionDate(String productionDate) { this.productionDate = productionDate; }

        public String getGtin() { return gtin; }
        public void setGtin(String gtin) { this.gtin = gtin; }

        public String getQuantity() { return quantity; }
        public void setQuantity(String quantity) { this.quantity = quantity; }
    }

    public static class CreateDocumentResponse {
        @JsonProperty("document_id")
        private String documentId;

        private String status;

        @JsonProperty("created_at")
        private String createdAt;

        public CreateDocumentResponse() {}

        public CreateDocumentResponse(String documentId, String status, String createdAt) {
            this.documentId = documentId;
            this.status = status;
            this.createdAt = createdAt;
        }

        public String getDocumentId() { return documentId; }
        public void setDocumentId(String documentId) { this.documentId = documentId; }

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }

        public String getCreatedAt() { return createdAt; }
        public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    }

    public static class SignedRequest {
        private CreateDocumentRequest document;
        private String signature;

        public SignedRequest() {}

        public SignedRequest(CreateDocumentRequest document, String signature) {
            this.document = document;
            this.signature = signature;
        }

        public CreateDocumentRequest getDocument() { return document; }
        public void setDocument(CreateDocumentRequest document) { this.document = document; }

        public String getSignature() { return signature; }
        public void setSignature(String signature) { this.signature = signature; }
    }

    public static class ApiException extends RuntimeException {
        public ApiException(String message) {
            super(message);
        }

        public ApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
