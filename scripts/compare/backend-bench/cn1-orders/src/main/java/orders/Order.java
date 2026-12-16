package orders;

import java.util.List;

public record Order(long id, String customer, String email, Address address, List<OrderLine> lines, double total) {
}
