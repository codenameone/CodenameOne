package bench;

import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class Api {
    private static final class Item {
        final int id;
        final String name;
        Item(int id, String name) { this.id = id; this.name = name; }
    }

    @GetMapping("/hello")
    public Map<String, Object> hello() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("message", "Hello, v1");
        return out;
    }

    /** Builds 10000 small objects and strings per request, then answers a checksum. */
    @GetMapping("/alloc")
    public Map<String, Object> alloc() {
        List<Item> items = new ArrayList<Item>();
        for (int i = 0; i < 10000; i++) {
            items.add(new Item(i, "item-" + i));
        }
        long sum = 0;
        for (Item it : items) {
            sum += it.name.length() + it.id;
        }
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("n", items.size());
        out.put("checksum", sum);
        return out;
    }
}
