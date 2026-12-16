package bench;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public final class Models {
    private Models() { }
    public record Address(@NotNull String street, @NotNull String city, @NotNull String region, @NotNull String postalCode, @NotNull String country) { }
    public record OrderLine(@NotEmpty String sku, @NotNull String description, @Min(1) int quantity, double unitPrice) { }
    public record NewOrder(@NotNull String customer, @NotNull String email, @NotNull @Valid Address address, @NotNull List<@Valid OrderLine> lines) { }
    public record Order(long id, String customer, String email, Address address, List<OrderLine> lines, double total) { }
}
