package bench;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MediaType;
import com.codename1.backend.test.MockMvc;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcResultMatchers.content;
import static com.codename1.backend.test.MockMvcResultMatchers.jsonPath;
import static com.codename1.backend.test.MockMvcResultMatchers.status;

@BackendTest
class ApiTest {
    @Autowired
    private MockMvc mvc;

    @Test void helloIsOk() throws Exception { mvc.perform(get("/hello")).andExpect(status().isOk()); }
    @Test void helloIsJson() throws Exception { mvc.perform(get("/hello")).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)); }
    @Test void helloMessage() throws Exception { mvc.perform(get("/hello")).andExpect(jsonPath("$.message").value("Hello, v1")); }
    @Test void allocCount() throws Exception { mvc.perform(get("/alloc")).andExpect(jsonPath("$.n").value(10000)); }
    @Test void unknownIs404() throws Exception { mvc.perform(get("/nowhere")).andExpect(status().isNotFound()); }
}
