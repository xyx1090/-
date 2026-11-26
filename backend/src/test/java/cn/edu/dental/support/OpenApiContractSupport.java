package cn.edu.dental.support;

import java.nio.file.*;
import java.time.OffsetDateTime;
import java.util.*;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

public final class OpenApiContractSupport {
    private static final ObjectMapper JSON=JsonMapper.builder().build();
    private static final JsonNode API=read();
    private static JsonNode read() {
        try { return JSON.readTree(Files.readString(Path.of("../specs/001-chain-dental-management/contracts/openapi.json"))); }
        catch(Exception e) { throw new IllegalStateException("接口契约不可读取",e); }
    }
    public static void response(String path,String method,int status,String body) {
        var definition=API.path("paths").path(path).path(method).path("responses").path(Integer.toString(status));
        assertFalse(definition.isMissingNode(),"契约未定义该响应");
        definition=resolve(definition);
        if(status==204) { assertTrue(body.isEmpty());return; }
        validate(definition.path("content").path("application/json").path("schema"),JSON.readTree(body));
    }
    private static JsonNode resolve(JsonNode schema) { return schema.has("$ref")?API.at(schema.get("$ref").asText().substring(1)):schema; }
    private static void validate(JsonNode schema,JsonNode value) {
        schema=resolve(schema);
        assertFalse(schema.isMissingNode(),"缺少 schema");
        if(schema.has("anyOf")) {
            for(var candidate:schema.get("anyOf")) { try { validate(candidate,value);return; } catch(AssertionError ignored) {} }
            fail("没有匹配的 anyOf 分支");
        }
        if(schema.has("const")) assertEquals(schema.get("const"),value);
        if(schema.has("enum")) { boolean match=false;for(var candidate:schema.get("enum")) if(candidate.equals(value)) match=true;assertTrue(match,"不允许的枚举"); }
        String type=schema.path("type").asText("");
        switch(type) {
            case "object" -> {
                assertTrue(value.isObject());
                for(var name:schema.path("required")) assertTrue(value.has(name.asText()),"缺少字段 "+name.asText());
                var props=schema.path("properties");
                for(var entry:value.properties()) {
                    if(props.has(entry.getKey())) validate(props.get(entry.getKey()),entry.getValue());
                    else assertNotEquals(false,schema.path("additionalProperties").asBoolean(true),"多余字段 "+entry.getKey());
                }
            }
            case "array" -> { assertTrue(value.isArray());for(var item:value) validate(schema.path("items"),item); }
            case "string" -> {
                assertTrue(value.isString());String text=value.asText();
                assertTrue(text.codePointCount(0,text.length())>=schema.path("minLength").asInt(0));
                assertTrue(text.codePointCount(0,text.length())<=schema.path("maxLength").asInt(Integer.MAX_VALUE));
                if(schema.has("pattern")) assertTrue(text.matches(schema.get("pattern").asText()));
                if("uuid".equals(schema.path("format").asText())) assertEquals(UUID.fromString(text).toString(),text.toLowerCase());
                if("date-time".equals(schema.path("format").asText())) assertDoesNotThrow(() -> OffsetDateTime.parse(text));
            }
            case "null" -> assertTrue(value.isNull());
            case "boolean" -> assertTrue(value.isBoolean());
            case "integer" -> assertTrue(value.isIntegralNumber());
            case "number" -> assertTrue(value.isNumber());
            case "" -> { }
            default -> fail("未支持的 schema 类型 "+type);
        }
    }
}
