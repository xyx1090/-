package cn.edu.dental.identity;

public interface WechatClient {
    record Identity(String appId, String openid) {
        @Override public String toString() { return "WechatIdentity[redacted]"; }
    }
    Identity exchange(String code);
}
