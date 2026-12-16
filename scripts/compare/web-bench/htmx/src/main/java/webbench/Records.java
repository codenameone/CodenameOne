package webbench;

import com.codename1.backend.HttpServer;
import com.codename1.backend.annotations.*;
import com.codename1.backend.mvc.*;

import java.util.ArrayList;
import java.util.List;

/** The list-filter-detail app: a page, a list fragment for the filter, a detail fragment. */
@Controller
public class Records {
    @GetMapping("/")
    public String page(@RequestParam(value = "q", required = false) String q, Model model) {
        model.addAttribute("records", filter(q));
        return "index";
    }

    @GetMapping("/list")
    public String list(@RequestParam(value = "q", required = false) String q, Model model) {
        model.addAttribute("records", filter(q));
        return "index :: rows";
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable("id") int id, Model model) {
        if (id < 1 || id > Data.ALL.size()) return null;
        model.addAttribute("rec", Data.ALL.get(id - 1));
        return "detail :: detail";
    }

    private static List<Rec> filter(String q) {
        if (q == null || q.length() == 0) return Data.ALL;
        String s = q.toLowerCase();
        List<Rec> out = new ArrayList<Rec>();
        for (int i = 0; i < Data.ALL.size(); i++) {
            Rec r = Data.ALL.get(i);
            if (r.getName().toLowerCase().indexOf(s) >= 0) out.add(r);
        }
        return out;
    }
}
