package io.github.g1thappens.chat.contract;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** One page of a list in protocol-neutral form; {@code nextCursor} is null on the last page. */
record Page<T>(List<T> items, @Nullable String nextCursor) {}
