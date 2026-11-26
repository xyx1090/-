package cn.edu.dental.shared;
import cn.edu.dental.identity.SessionService;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
@Component
public class LoadSessionRunner {
 private final Environment env;private final DemoSeedRunner seed;private final SessionService sessions;
 public LoadSessionRunner(Environment env,DemoSeedRunner seed,SessionService sessions){this.env=env;this.seed=seed;this.sessions=sessions;}
 public List<Map<String,Object>> prepare(){
  if(!Arrays.asList(env.getActiveProfiles()).equals(List.of("test"))||!env.getProperty("spring.datasource.url","").matches("jdbc:postgresql://127\\.0\\.0\\.1:5432/dental_test\\?currentSchema=dental")||!env.getProperty("server.address","").equals("127.0.0.1"))throw new IllegalStateException("负载会话只允许显式本机测试环境");
  var users=seed.seed("Full");var result=new ArrayList<Map<String,Object>>();
  for(int i=1;i<=13;i++)add(result,users,"patient-"+i,"PATIENT");
  for(int i=1;i<=4;i++)add(result,users,"doctor-"+i,"DOCTOR");
  for(int i=1;i<=2;i++)add(result,users,"manager-"+i,"CLINIC_MANAGER");
  add(result,users,"chain-admin","CHAIN_ADMIN");return result;
 }
 private void add(List<Map<String,Object>> result,Map<String,UUID> users,String name,String role){var token=sessions.issue(users.get(name));result.add(Map.of("token",token.accessToken(),"userId",users.get(name),"role",role));}
}
