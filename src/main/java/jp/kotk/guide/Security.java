package jp.kotk.guide;

import org.springframework.context.annotation.*;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class Security {
    @Bean
    BCryptPasswordEncoder passwords() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService users(JdbcClient db) {
        return name -> db.sql("select password_hash from members where username=? and not exists(select 1 from suspended where suspended.username=members.username)")
            .param(name).query(String.class).optional()
            .map(hash -> User.withUsername(name).password(hash).roles(name.equals(ADMIN)?"ADMIN":"MEMBER").build())
            .orElseThrow(() -> new UsernameNotFoundException("利用者が見つかりません"));
    }

    static final String ADMIN="!operator";

    @Bean
    org.springframework.boot.ApplicationRunner adminSetup(JdbcClient db,BCryptPasswordEncoder encoder) {
        return args->{
            String password=System.getenv("GUIDE_OPERATOR_PASSWORD");
            String hash=password!=null&&password.length()>=16&&password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=72
                ? encoder.encode(password) : "disabled";
            int changed=db.sql("update members set password_hash=? where username=?").params(hash,ADMIN).update();
            if(changed==0 && !hash.equals("disabled"))db.sql("insert into members values(?,?)").params(ADMIN,hash).update();
        };
    }

    @Bean
    SecurityFilterChain app(HttpSecurity http,JdbcClient db) throws Exception {
        http.addFilterBefore(new AccountLimit(java.time.Clock.systemUTC()),
            org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class);
        http.addFilterAfter(new OncePerRequestFilter() {
            protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
                    throws java.io.IOException,ServletException {
                var auth=SecurityContextHolder.getContext().getAuthentication();
                if(auth!=null && db.sql("select count(*) from suspended where username=?")
                    .param(auth.getName()).query(Integer.class).single()>0) {
                    SecurityContextHolder.clearContext();
                    if(request.getSession(false)!=null)request.getSession(false).invalidate();
                    response.sendError(403);return;
                }
                chain.doFilter(request,response);
            }
        },SecurityContextHolderFilter.class);
        http.authorizeHttpRequests(a -> a
                .requestMatchers("/admin","/admin/**").hasRole("ADMIN")
                .requestMatchers("/account", "/register", "/error").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET,
                    "/", "/g/*", "/s/*", "/u/*", "/write", "/assets/**", "/reminder.js", "/example/impact").permitAll()
                .anyRequest().authenticated())
            .formLogin(f -> f.loginPage("/account").loginProcessingUrl("/login")
                .failureUrl("/account?error").defaultSuccessUrl("/", false).permitAll())
            .logout(l -> l.logoutSuccessUrl("/"))
            .headers(h -> h.contentSecurityPolicy(p -> p.policyDirectives(
                "default-src 'self'; img-src 'self' data:; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")));
        return http.build();
    }
}
