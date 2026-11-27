package com.portlite.quote;

import jakarta.persistence.Embeddable;

@Embeddable
record QuoteContainer(String containerType, int quantity) {
}
