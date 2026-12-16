package orders;

import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.RestController;
import java.util.LinkedHashMap;
import java.util.Map;

/** Reference endpoint only, to compare with the earlier /hello numbers; not part of the orders application. */
@RestController
public class HelloApi {
    @GetMapping("/hello")
    public Map<String, Object> hello() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("message", "Hello, v1");
        return out;
    }
}
