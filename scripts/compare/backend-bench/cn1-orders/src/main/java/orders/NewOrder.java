package orders;

import com.codename1.backend.validation.Valid;
import java.util.List;

public record NewOrder(String customer, String email, Address address, @Valid List<OrderLine> lines) {
}
