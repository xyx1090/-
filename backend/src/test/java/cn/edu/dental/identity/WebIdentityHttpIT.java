package cn.edu.dental.identity;

import cn.edu.dental.shared.DemoSeedRunner;
import cn.edu.dental.support.NativePostgresTestSupport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebIdentityHttpIT extends NativePostgresTestSupport {
    @Value("${local.server.port}") int port;
    @Autowired WebAccounts accounts;
    @Autowired DemoSeedRunner demos;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient browser = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @Test
    void patientRegistrationIssuesBearerAndPreservesPasswordAccount() throws Exception {
        String username = "web-" + UUID.randomUUID().toString().substring(0, 8);
        String password = "test-web-Password-1!";
        var fields = Map.of("username", username, "password", password, "name", "测试患者", "mobile", "19900000001");
        assertEquals(401, call("POST", "/auth/web/register", fields, web()).statusCode());
        var signup = call("POST", "/auth/patient/register", fields, Map.of());
        var response = parsed(signup, 200);
        assertTrue(signup.headers().firstValue("Set-Cookie").isEmpty());
        assertTrue(response.get("me").get("grants").isEmpty());
        String token = response.get("accessToken").asText();
        var user = UUID.fromString(response.get("me").get("userId").asText());
        assertNotEquals(password, runtimeDatabase().queryForObject(
            "SELECT password_hash FROM web_credential WHERE user_id=?", String.class, user));
        assertEquals("19900000001", parsed(call("GET", "/me/patient", null, bearer(token)), 200).get("mobile").asText());

        var credentials = Map.of("username", username, "password", password);
        var blocked = call("POST", "/auth/web/login", credentials, web());
        assertEquals("PATIENT_MINIPROGRAM_REQUIRED", parsed(blocked, 403).get("code").asText());
        var staleCookie = Map.of("X-Dental-Web", "1", "Cookie", "dental_web_session=" + token);
        assertTrue(parsed(call("GET", "/auth/web/session", null, staleCookie), 200).get("me").isNull());
        assertEquals(401, call("GET", "/me/patient", null, staleCookie).statusCode());

        assertEquals(409, call("POST", "/auth/patient/register", fields, Map.of()).statusCode());
        assertEquals(204, call("DELETE", "/auth/session", null, bearer(token)).statusCode());
        assertEquals(401, call("GET", "/me/patient", null, bearer(token)).statusCode());
        var login = parsed(call("POST", "/auth/patient/login", credentials, Map.of()), 200);
        assertEquals(user.toString(), login.get("me").get("userId").asText());
        accounts.reset(username,"changed-web-Test-1!");
        assertEquals(401, call("GET", "/me/patient", null, bearer(login.get("accessToken").asText())).statusCode());
        assertEquals(401, call("POST", "/auth/patient/login", credentials, Map.of()).statusCode());
    }

    @Test
    void patientBookingReachesDoctorAndClinicManagerButNotAnotherDoctor() throws Exception {
        resetFixtures();
        demos.seed("Teaching");
        var demoList = parsed(call("GET", "/auth/web/demo-accounts", null, web()), 200);
        assertEquals(7, demoList.size());
        assertFalse(demoList.toString().contains("dental-booking-demo"));
        for (var account : demoList) {
            assertFalse(account.get("passwordMatched").asBoolean());
            assertEquals(4, account.size());
            assertFalse(account.get("name").asText().isBlank());
        }
        assertEquals("周明远",demoList.get(0).get("name").asText());
        assertEquals("林雅宁",demoList.get(1).get("name").asText());
        assertEquals("许文清",demoList.get(2).get("name").asText());
        assertEquals("医生",demoList.get(3).get("label").asText());
        assertEquals("陈知行",demoList.get(3).get("name").asText());
        var checked = parsed(call("POST", "/auth/web/demo-accounts", Map.of("password", "DentalBooking123!"), web()), 200);
        for (var account : checked) assertTrue(account.get("passwordMatched").asBoolean());
        assertEquals(401, call("POST", "/auth/web/demo-accounts", Map.of("password", "invalid-test-password"), web()).statusCode());
        var patient = parsed(call("POST", "/auth/patient/login", demoCredentials("dental-booking-demo"), Map.of()), 200);
        var patientHeaders = bearer(patient.get("accessToken").asText());
        var doctor = staffCookie("dental-booking-doctor-1");
        var manager = staffCookie("dental-demo-manager-1");
        var otherDoctor = staffCookie("dental-booking-doctor-2");
        assertEquals(401, call("POST", "/auth/patient/login", demoCredentials("dental-booking-doctor-1"), Map.of()).statusCode());
        var profile = parsed(call("GET", "/auth/web/session", null, doctor), 200);
        assertEquals("医生",profile.get("staffIdentity").get("role").asText());
        assertEquals("陈知行",profile.get("staffIdentity").get("name").asText());
        var identity = parsed(call("GET","/auth/web/session",null,manager),200).get("staffIdentity");
        assertEquals("演示甲诊所经理",identity.get("role").asText());
        assertEquals("林雅宁",identity.get("name").asText());
        var me = profile.get("me");
        String clinic = me.get("grants").get(0).get("clinicId").asText();
        String doctorId = me.get("doctorId").asText();
        String from = java.net.URLEncoder.encode(OffsetDateTime.now().toString(), java.nio.charset.StandardCharsets.UTF_8);
        String to = java.net.URLEncoder.encode(OffsetDateTime.now().plusDays(8).toString(), java.nio.charset.StandardCharsets.UTF_8);
        String catalog = "/clinics/" + clinic;
        var slots = parsed(call("GET", catalog + "/slots?doctorId=" + doctorId + "&from=" + from + "&to=" + to, null, Map.of()), 200);
        var service = parsed(call("GET", catalog + "/services", null, Map.of()), 200).get("items").get(0).get("id").asText();
        var appointment = parsed(call("POST", "/appointments",
            Map.of("serviceId", service, "slotId", slots.get("items").get(0).get("id").asText()), write(patientHeaders)), 201);
        String id = appointment.get("id").asText();
        String filter = "&from=" + from + "&clinicId=" + clinic;
        assertTrue(parsed(call("GET", "/appointments?scope=SELF" + filter, null, patientHeaders), 200).get("items").toString().contains(id));
        assertTrue(parsed(call("GET", "/appointments?scope=STAFF" + filter, null, doctor), 200).get("items").toString().contains(id));
        assertTrue(parsed(call("GET", "/appointments?scope=STAFF" + filter, null, manager), 200).get("items").toString().contains(id));
        assertEquals(404, call("GET", "/appointments/" + id, null, otherDoctor).statusCode());
        assertEquals(id, runtimeDatabase().queryForObject("SELECT id FROM appointment WHERE id=?", UUID.class, UUID.fromString(id)).toString());
        assertEquals(200, call("POST", "/appointments/" + id + "/cancel",
            Map.of("type", "PATIENT", "reasonCode", "OTHER", "reason", "联调结束", "occurredAt", OffsetDateTime.now().toString(),
                "expectedVersion", appointment.get("version").asLong()), write(patientHeaders)).statusCode());
        assertEquals("PATIENT_CANCELLED", parsed(call("GET", "/appointments/" + id, null, doctor), 200).get("status").asText());
    }

    @Test
    void materialRequestsPersistAndOnlyTheirClinicManagerCanReview() throws Exception {
        resetFixtures();
        demos.seed("Teaching");
        var doctor = staffCookie("dental-booking-doctor-1");
        var managerA = staffCookie("dental-demo-manager-1");
        var managerB = staffCookie("dental-demo-manager-2");
        var clinic = parsed(call("GET","/auth/web/session",null,doctor),200).get("me").get("grants").get(0).get("clinicId").asText();
        var lines = java.util.List.of(Map.of("code","DC-001","quantity",4),Map.of("code","DC-003","quantity",6));
        var input = new java.util.HashMap<>(Map.of("clinicId",clinic,"priority","NORMAL","purpose","用例物料申请",
            "expectedVersion",0,"submit",false,"lines",lines));
        var key = write(doctor);
        var draft = parsed(call("POST","/material-requests",input,key),201);
        String id = draft.get("request").get("id").asText();
        String path = "/material-requests/" + id;
        assertEquals(id, parsed(call("POST","/material-requests",input,key),201).get("request").get("id").asText());
        assertEquals("DRAFT",draft.get("request").get("status").asText());
        assertEquals(404, call("GET",path,null,managerA).statusCode());

        input.put("expectedVersion",1);
        input.put("submit",true);
        var submitted = parsed(call("PUT",path,input,write(doctor)),200).get("request");
        assertEquals("SUBMITTED",submitted.get("status").asText());
        assertEquals(2,parsed(call("GET",path,null,managerA),200).get("lines").size());
        assertEquals(404,call("GET",path,null,managerB).statusCode());
        var review = Map.of("decision","REJECTED","note","请补充用途","expectedVersion",submitted.get("version").asLong());
        assertEquals(404,call("POST",path+"/review",review,write(managerB)).statusCode());
        assertEquals("REJECTED",parsed(call("POST",path+"/review",review,write(managerA)),200).get("request").get("status").asText());
        input.put("expectedVersion",3);
        input.put("purpose","补充供本周口腔检查所需物料");
        parsed(call("PUT",path,input,write(doctor)),200);
        var approved = parsed(call("POST",path+"/review",Map.of("decision","APPROVED","note","","expectedVersion",4),write(managerA)),200);
        assertEquals("APPROVED",approved.get("request").get("status").asText());
        assertEquals("APPROVED",parsed(call("GET",path,null,doctor),200).get("request").get("status").asText());
        assertEquals(10,runtimeDatabase().queryForObject("SELECT sum(quantity) FROM material_request_line WHERE request_id=?",
            Integer.class,UUID.fromString(id)));
        assertEquals(1,parsed(call("GET","/material-requests?scope=CLINIC",null,managerB),200).get("total").asInt());
        assertEquals(0,parsed(call("GET","/material-requests?scope=CLINIC&clinicId="+clinic,null,managerB),200).get("total").asInt());
    }

    @Test
    void invalidPhoneIsRejectedAndSharedContactDoesNotLinkPatientAccounts() throws Exception {
        String username = "web-" + UUID.randomUUID().toString().substring(0, 8);
        var fields = new java.util.HashMap<>(Map.of("username", username, "password", "test-web-Password-1!",
            "name", "测试患者", "mobile", "123"));
        assertEquals(422, call("POST", "/auth/patient/register", fields, Map.of()).statusCode());
        fields.put("mobile", "19900000002");
        var first = parsed(call("POST", "/auth/patient/register", fields, Map.of()), 200);
        fields.put("username", username + "x");
        var second = parsed(call("POST", "/auth/patient/register", fields, Map.of()), 200);
        assertNotEquals(first.get("me").get("patientId"), second.get("me").get("patientId"));
    }

    private Map<String,String> staffCookie(String username) throws Exception {
        var response = call("POST", "/auth/web/login", demoCredentials(username), web());
        parsed(response, 200);
        String cookie = response.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("HttpOnly") && cookie.contains("Secure") && cookie.contains("SameSite=Strict"));
        return Map.of("X-Dental-Web", "1", "Cookie", cookie.split(";", 2)[0]);
    }

    private JsonNode parsed(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode(), () -> "HTTP " + response.statusCode() + (response.statusCode() >= 400 ? " " + response.body() : ""));
        return json.readTree(response.body());
    }
    private static Map<String,String> web() { return Map.of("X-Dental-Web", "1"); }
    private static Map<String,String> bearer(String token) { return Map.of("Authorization", "Bearer " + token); }
    private static Map<String,String> demoCredentials(String username) { return Map.of("username", username, "password", "DentalBooking123!"); }
    private static Map<String,String> write(Map<String,String> identity) {
        var headers = new java.util.HashMap<>(identity);
        headers.put("Idempotency-Key", UUID.randomUUID().toString());
        return headers;
    }

    private HttpResponse<String> call(String method, String path, Object payload, Map<String,String> headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path)).timeout(Duration.ofSeconds(8));
        headers.forEach(request::header);
        if (payload != null) request.header("Content-Type", "application/json");
        return browser.send(request.method(method, payload == null ? HttpRequest.BodyPublishers.noBody() :
            HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build(), HttpResponse.BodyHandlers.ofString());
    }
}
