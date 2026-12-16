package orders;

import com.codename1.backend.annotations.GetMapping;
import com.codename1.backend.annotations.PathVariable;
import com.codename1.backend.annotations.PostMapping;
import com.codename1.backend.annotations.RequestBody;
import com.codename1.backend.annotations.RequestMapping;
import com.codename1.backend.annotations.RequestParam;
import com.codename1.backend.annotations.RestController;
import com.codename1.backend.validation.Valid;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@RestController
@RequestMapping("/orders")
public class OrdersApi {
    private final Map<Long, Order> orders = new LinkedHashMap<Long, Order>();
    private final AtomicLong ids = new AtomicLong(1000);

    public OrdersApi() {
        for (int i = 1; i <= 1000; i++) {
            List<OrderLine> lines = new ArrayList<OrderLine>();
            for (int j = 0; j < 20; j++) {
                lines.add(new OrderLine("SKU-WIDGET-" + (i * 20 + j), "Widget number " + j + " of order " + i, 1 + j % 5, 9.5 + j));
            }
            orders.put((long) i, new Order(i, "Customer " + i, "customer" + i + "@example.com",
                    new Address("1 Main Street", "Springfield", "IL", "62701", "US"), lines, total(lines)));
        }
    }

    private static double total(List<OrderLine> lines) {
        double sum = 0;
        for (OrderLine l : lines) {
            sum += l.quantity() * l.unitPrice();
        }
        return sum;
    }

    @PostMapping
    public Order place(@Valid @RequestBody NewOrder n) {
        return new Order(ids.incrementAndGet(), n.customer(), n.email(), n.address(), n.lines(), total(n.lines()));
    }

    @GetMapping("/{id}")
    public Order find(@PathVariable("id") long id) {
        return orders.get(id);
    }

    @GetMapping
    public List<Order> list(@RequestParam(value = "limit", defaultValue = "20") int limit) {
        List<Order> out = new ArrayList<Order>();
        for (Order o : orders.values()) {
            if (out.size() >= limit) {
                break;
            }
            out.add(o);
        }
        return out;
    }
}
