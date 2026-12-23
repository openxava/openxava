package org.openxava.chattest.model;

import java.math.*;
import java.time.*;
import java.util.*;

import jakarta.persistence.*;

import org.openxava.annotations.*;
import org.openxava.jpa.*;

import lombok.*;

@Entity @Getter @Setter
@View(members="data [ number; name; photo; address; city ], location") // With no country to test a case
@View(name="Simple", members="number, name") 
@Tab(properties="number, name, photo, address, city, country") 
public class Customer {
	
	// Not stored in any entity on purpose: chat tests can only pass if the business tool is used
	private static final BigDecimal COLLECTION_FEE = new BigDecimal("37.53");
	private static final BigDecimal COLLECTIVE_QUERY_FEE = new BigDecimal("12.41");

	@Id
	int number;
	
	@Column(length=40) 
	String name;
	
	@File
	@Column(length=32)
	String photo;
	
	@Column(length=40) 
	String address; 	

	@ReadOnly // To test a case
	@Column(length=40)
	String city; 
	
	@Column(length=40)
	String country; 
	
	@Coordinates 
	@Column(length=50)
	String location; 
	
	@ChatTool("Official balance of the customer according to the internal accounts receivable rules of the company. Use it for questions about how much a customer owes or their balance")
	public BigDecimal calculateBalance() {
		Object[] result = (Object[]) XPersistence.getManager().createQuery(
			"select sum(i.total), count(i) from Invoice i where i.customer.number = :number and i.paid = false")
			.setParameter("number", number)
			.getSingleResult();
		BigDecimal invoicesTotal = (BigDecimal) result[0];
		if (invoicesTotal == null) return BigDecimal.ZERO;
		long invoiceCount = (Long) result[1];
		return invoicesTotal.add(COLLECTION_FEE.multiply(new BigDecimal(invoiceCount)));
	}
	
	@ChatTool("Best customer in a date range: the customer with the highest collected invoice total between from and to dates. Use it for questions about the best or top customer in a period")
	public static Customer getBestCustomer(LocalDate from, LocalDate to) {
		List<Customer> result = XPersistence.getManager().createQuery(
			"select i.customer from Invoice i where i.date between :from and :to " +
			"and i.paid = true group by i.customer order by sum(i.total) desc", Customer.class)
			.setParameter("from", from)
			.setParameter("to", to)
			.setMaxResults(1)
			.getResultList();
		return result.isEmpty()?null:result.get(0);
	}
	
	@ChatTool("Total balance of a collection of customers: sum of the balances of all of them. Use it for questions about the total balance of several customers at once")
	public static BigDecimal getTotalBalance(Collection<Customer> customers) {
		BigDecimal result = COLLECTIVE_QUERY_FEE;
		for (Customer customer: customers) {
			result = result.add(customer.calculateBalance());
		}
		return result;
	}
	
}
