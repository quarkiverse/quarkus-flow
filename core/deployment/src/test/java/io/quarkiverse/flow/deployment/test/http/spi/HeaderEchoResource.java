package io.quarkiverse.flow.deployment.test.http.spi;

import java.util.HashMap;
import java.util.Map;

import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

@Path("filter-echo")
public class HeaderEchoResource {

    @POST
    public Map<String, Object> echo(@HeaderParam(RecordingRequestFilter.HEADER) String filteredBy,
            @HeaderParam(RecordingRequestFilter.CUSTOMIZED_HEADER) String customized) {
        Map<String, Object> result = new HashMap<>();
        result.put("filteredBy", filteredBy);
        result.put("customized", customized);
        return result;
    }
}
