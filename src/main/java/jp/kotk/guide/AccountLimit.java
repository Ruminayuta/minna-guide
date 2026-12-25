package jp.kotk.guide;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import org.springframework.web.filter.OncePerRequestFilter;

// 認証前の処理が一度に集中するのを抑える。IPはメモリ内で1分ごとに破棄。
class AccountLimit extends OncePerRequestFilter {
    private final Clock clock;
    private final HashMap<String,Integer> counts=new HashMap<>();
    private long minute=-1;

    AccountLimit(Clock clock){this.clock=clock;}

    synchronized boolean accept(String address,boolean registration) {
        long current=clock.millis()/60000;
        if(current!=minute){
            counts.clear();
            minute=current;
        }
        String key=(registration?"register:":"login:")+address;
        if(counts.size()>=10000 && !counts.containsKey(key))return false;
        return counts.merge(key,1,Integer::sum)<=(registration?5:15);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws IOException, ServletException {
        String path=req.getRequestURI().substring(req.getContextPath().length());
        boolean registration="/register".equals(path);
        if ("POST".equals(req.getMethod()) && (registration || "/login".equals(path))
                && !accept(req.getRemoteAddr(),registration)) {
            res.setStatus(429);
            res.setHeader("Retry-After","60");
            res.setContentType("text/html;charset=UTF-8");
            res.getWriter().write("""
                <!doctype html><html lang="ja"><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>しばらくお待ちください</title><link rel="stylesheet" href="/assets/style.css">
                <main class="paper"><h1>しばらくお待ちください</h1>
                <p>操作が集中しています。1分後にもう一度お試しください。</p>
                <a href="/account">ログイン画面に戻る</a></main></html>
                """);
            return;
        }
        chain.doFilter(req,res);
    }
}
