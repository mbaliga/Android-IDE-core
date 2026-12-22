// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fonebrew.data.search.semantic

import dev.fonebrew.domain.search.SearchHit
import dev.fonebrew.domain.search.query.ParsedQuery

/** Search by meaning waits for its model on iPhone; search by words does the finding until then. */
class SemanticSearchService { val isActive get() = false; class Fused(val hits: List<SearchHit>); fun fuse(p: ParsedQuery, l: List<SearchHit>): Fused? = null }
