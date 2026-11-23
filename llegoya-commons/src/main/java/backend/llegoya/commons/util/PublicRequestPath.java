package backend.llegoya.commons.util;

import java.nio.charset.StandardCharsets;
import org.springframework.web.util.UriUtils;

public final class PublicRequestPath {
    private PublicRequestPath() {}

    public static String sanitize(String path, String contextPath) {
        int segmentStart = contextPath.length() + 1;
        int segmentEnd = path.indexOf('/', segmentStart);
        if (segmentEnd < 0) {
            return path;
        }
        String segment = path.substring(segmentStart, segmentEnd).split(";", 2)[0];
        try {
            if ("seguimiento".equals(UriUtils.decode(segment, StandardCharsets.UTF_8))) {
                return contextPath + "/seguimiento/{token}";
            }
        } catch (IllegalArgumentException ignored) {
            // La secuencia inválida no identifica una ruta de seguimiento.
        }
        return path;
    }
}
