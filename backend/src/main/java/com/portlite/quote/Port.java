package com.portlite.quote;

import java.math.BigDecimal;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
class Port {

	@Id
	String code;

	String name;

	String country;

	BigDecimal latitude;

	BigDecimal longitude;

	protected Port() {
	}

}
