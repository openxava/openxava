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
	
	@ChatTool("Balance of the customer: sum of the totals of their unpaid invoices. Use it for questions about how much a customer owes or their balance")
	public BigDecimal getBalance() {
		BigDecimal result = (BigDecimal) XPersistence.getManager().createQuery(
			"select sum(i.total) from Invoice i where i.customer.number = :number and i.paid = false")
			.setParameter("number", number)
			.getSingleResult();
		return result == null?BigDecimal.ZERO:result;
	}
	
	@ChatTool("Best customer in a date range: the customer with the highest sum of invoice totals between from and to dates. Use it for questions about the best or top customer in a period")
	public static Customer getBestCustomer(LocalDate from, LocalDate to) {
		List<Customer> result = XPersistence.getManager().createQuery(
			"select i.customer from Invoice i where i.date between :from and :to " +
			"group by i.customer order by sum(i.total) desc", Customer.class)
			.setParameter("from", from)
			.setParameter("to", to)
			.setMaxResults(1)
			.getResultList();
		return result.isEmpty()?null:result.get(0);
	}
	
	@ChatTool("Total balance of a collection of customers: sum of the balances of all of them. Use it for questions about the total balance of several customers at once")
	public static BigDecimal getTotalBalance(Collection<Customer> customers) {
		BigDecimal result = BigDecimal.ZERO;
		for (Customer customer: customers) {
			result = result.add(customer.getBalance());
		}
		return result;
	}
	
}
