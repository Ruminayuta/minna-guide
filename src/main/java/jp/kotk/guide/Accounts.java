package jp.kotk.guide;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
class Accounts {
    private final JdbcClient db;
    private final BCryptPasswordEncoder encoder;

    Accounts(JdbcClient db, BCryptPasswordEncoder encoder) {
        this.db = db;
        this.encoder = encoder;
    }

    @GetMapping("/account")
    String login(Principal user) {
        return user == null ? "account" : "redirect:/";
    }

    @PostMapping("/register")
    String register(@RequestParam String username, @RequestParam String password, Model model) {
        if (!username.matches("[\\p{L}\\p{N}_-]{2,24}") || password.isBlank()
                || password.length() < 10 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            model.addAttribute("problem","名前は文字・数字・_・-の2〜24文字、パスワードは10文字以上72バイト以内です。");
            return "account";
        }
        try {
            db.sql("insert into members values (?,?)").params(username,encoder.encode(password)).update();
        } catch (DuplicateKeyException taken) {
            model.addAttribute("problem","この名前はすでに使われています。");
            return "account";
        }
        return "redirect:/account?created";
    }
}
