package io.paysentinel.identity;

import java.util.*;

public record MerchantPrincipal(UUID userId, UUID merchantId, Set<String> roles, boolean apiKey) {}
