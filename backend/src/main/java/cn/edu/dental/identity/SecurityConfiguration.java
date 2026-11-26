package cn.edu.dental.identity;

import cn.edu.dental.shared.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.*;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.*;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication(type=org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {
    @Bean SecurityFilterChain apiSecurity(HttpSecurity http,SessionService sessions,AccessScope scope,ErrorResponses errors,org.springframework.core.env.Environment env) throws Exception {
        http.csrf(c -> c.disable()).formLogin(c -> c.disable()).httpBasic(c -> c.disable())
                .logout(c -> c.disable()).requestCache(c -> c.disable())
                .sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(c -> {
                    if(env.getProperty("dental.dev-auth-enabled",Boolean.class,false)) c.requestMatchers(HttpMethod.POST,"/api/v1/dev/session").permitAll();
                    c
                        .requestMatchers(HttpMethod.GET,"/","/index.html","/web/**").permitAll()
                        .requestMatchers(HttpMethod.HEAD,"/","/index.html","/web/**").permitAll()
                        .requestMatchers(HttpMethod.GET,"/api/v1/health").permitAll()
                        .requestMatchers(HttpMethod.GET,"/api/v1/clinics","/api/v1/clinics/*/doctors","/api/v1/clinics/*/services","/api/v1/clinics/*/slots").permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/v1/auth/wechat/login").permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/v1/auth/web/login","/api/v1/auth/patient/login","/api/v1/auth/patient/register").permitAll()
                        .requestMatchers(HttpMethod.GET,"/api/v1/auth/web/session").permitAll()
                        .requestMatchers(HttpMethod.GET,"/api/v1/auth/web/demo-accounts").permitAll()
                        .requestMatchers(HttpMethod.POST,"/api/v1/auth/web/demo-accounts").permitAll()
                        .requestMatchers(HttpMethod.DELETE,"/api/v1/auth/web/session").permitAll()
                        .requestMatchers("/api/v1/**").authenticated().anyRequest().denyAll();
                })
                .exceptionHandling(c -> c
                        .authenticationEntryPoint((req,res,e) -> errors.write(req,res,ApiException.unauthorized()))
                        .accessDeniedHandler((req,res,e) -> errors.write(req,res,ApiException.forbidden())))
                .addFilterBefore(new BearerFilter(sessions,scope,errors),UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
    private static class BearerFilter extends OncePerRequestFilter {
        private final SessionService sessions;
        private final AccessScope scope;
        private final ErrorResponses errors;
        BearerFilter(SessionService sessions,AccessScope scope,ErrorResponses errors) { this.sessions=sessions;this.scope=scope;this.errors=errors; }
        @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws ServletException,IOException {
            res.setHeader("X-Request-Id",errors.requestId(req).toString());
            res.setHeader("Cache-Control","no-store");
            try {
                String header=req.getHeader("Authorization");
                boolean webRequest="1".equals(req.getHeader(WebIdentityController.HEADER));
                String path=req.getServletPath();
                boolean openWebAction=path.equals("/api/v1/auth/web/login") || path.equals("/api/v1/auth/web/demo-accounts");
                if (path.startsWith("/api/v1/auth/web/") && !webRequest) throw ApiException.forbidden();
                if(header!=null) {
                    if(!header.startsWith("Bearer ")) throw ApiException.unauthorized();
                    authenticate(req,header.substring(7),webRequest);
                } else if (webRequest && !openWebAction && req.getCookies()!=null) {
                    for (Cookie cookie : req.getCookies()) {
                        if (!WebIdentityController.COOKIE.equals(cookie.getName())) continue;
                        try { authenticate(req,cookie.getValue(),!path.equals("/api/v1/auth/web/session") || !req.getMethod().equals("DELETE")); }
                        catch (ApiException failure) {
                            if (!path.equals("/api/v1/auth/web/session") || failure.status()!=401) throw failure;
                        }
                        break;
                    }
                }
                chain.doFilter(req,res);
            } catch(ApiException e) { errors.write(req,res,e); }
            catch(DataAccessException e) { errors.write(req,res,new ApiException(503,"TEMPORARILY_UNAVAILABLE","服务暂时不可用，请稍后重试")); }
            finally { SecurityContextHolder.clearContext(); }
        }
        private void authenticate(HttpServletRequest request,String token,boolean staffOnly) {
            var actor=sessions.authenticate(token);
            if(staffOnly && !scope.current(actor.userId()).staff()) throw ApiException.unauthorized();
            request.setAttribute(ErrorResponses.ACTOR,actor);
            var context=SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new UsernamePasswordAuthenticationToken(actor,null,List.of()));
            SecurityContextHolder.setContext(context);
        }
    }
}
