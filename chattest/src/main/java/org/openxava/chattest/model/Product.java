package org.openxava.chattest.model;

import java.math.*;

import jakarta.persistence.*;

import org.openxava.annotations.*;
import org.openxava.jpa.*;

import lombok.*;

@Entity @Getter @Setter
public class Product {
	
	private static final long LOYALTY_POINTS_PER_UNIT = 37;
	
	@Id @Column(length=9)
	int number;
	
	@Column(length=40) @Required
	String description;
	
	@Required
	BigDecimal unitPrice;

	@ManyToOne(fetch=FetchType.LAZY)
	@DescriptionsList
	Category category;

	@ManyToOne(fetch=FetchType.LAZY)
	@DescriptionsList
	ProductState state;
	
	@Files
	@Column(length=32)
	String photos; 
	
	@Embedded
	Features features;
	
	@ChatTool("Units of this product sold in a year: sum of the quantities in the details of the paid invoices of that year, because the company only recognizes a sale when it is collected. Use it for questions about how many units of a product were sold in a year")
	public long getQuantitySold(int year) {
		Long result = XPersistence.getManager().createQuery(
			"select sum(d.quantity) from Invoice i join i.details d " +
			"where d.product.number = :number and i.year = :year and i.paid = true", Long.class)
			.setParameter("number", number)
			.setParameter("year", year)
			.getSingleResult();
		return result == null?0:result;
	}
	
	@ChatTool("Loyalty points that a customer has earned with this product according to the loyalty program of the company. Use it for questions about the loyalty points of a customer")
	public long calculateLoyaltyPoints(Customer customer) {
		Long units = XPersistence.getManager().createQuery(
			"select sum(d.quantity) from Invoice i join i.details d " +
			"where d.product.number = :number and i.customer.number = :customer and i.paid = true", Long.class)
			.setParameter("number", number)
			.setParameter("customer", customer.getNumber())
			.getSingleResult();
		return units == null?0:units * LOYALTY_POINTS_PER_UNIT;
	}

}

