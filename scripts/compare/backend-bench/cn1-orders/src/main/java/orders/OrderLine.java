package orders;

import com.codename1.backend.validation.Min;
import com.codename1.backend.validation.NotEmpty;

public record OrderLine(@NotEmpty String sku, String description, @Min(1) int quantity, double unitPrice) {
}
