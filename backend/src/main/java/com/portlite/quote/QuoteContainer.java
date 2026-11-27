package com.portlite.quote;

import jakarta.persistence.Embeddable;

@Embeddable
public record QuoteContainer(String containerType, int quantity) {
}
