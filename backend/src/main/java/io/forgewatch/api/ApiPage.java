package io.forgewatch.api;

import java.util.List;

public record ApiPage<T>(List<T> items, int page, int size, long total) {}
