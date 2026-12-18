package org.openxava.chattest.model;

import java.math.*;
import java.time.*;
import java.util.*;

import jakarta.persistence.*;

import org.openxava.annotations.*;
import org.openxava.calculators.*;
import org.openxava.validators.*;
import org.openxava.chattest.filters.StartYearFilter;
import org.openxava.model.*;

import lombok.*;

@Entity @Getter @Setter
@View(members=
	"year, number, date;" +
	"customer;" +
	"details { details };" +
	"remarks { remarks }"
)
@Tab(baseCondition="year >= ?", filter= StartYearFilter.class,
	properties="year, number, date, customer.name, total, remarks")
public class Invoice extends Identifiable {
	
	@DefaultValueCalculator(CurrentYearCalculator.class)
	@Column(length=4) @Required
	int year;
	
	@Column(length=6) @Required
	int number;
	
	@Required @DefaultValueCalculator(CurrentLocalDateCalculator.class) 
	LocalDate date;
	
	@Column(length=2) @Required
	@DefaultValueCalculator(value=IntegerCalculator.class, properties=@PropertyValue(name="value", value="21"))
	int taxPercentage;
	
	@ReferenceView("Simple") 
	@ManyToOne(optional=false, fetch=FetchType.LAZY)
	Customer customer;
	
	@ElementCollection @OrderColumn
	@ListProperties("product.number, product.description, unitPrice, quantity, amount+[invoice.taxPercentage, invoice.tax, invoice.total]") 
	List<Detail> details;
	
	@HtmlText
	String remarks;
	
	@ReadOnly @Money
	@Calculation("sum(details.amount) * taxPercentage / 100")
	BigDecimal tax;
	
	@ReadOnly @Money
	@Calculation("sum(details.amount) + tax")
	BigDecimal total;	
	
	@Hidden // Must be hidden in order not be see by the LLM, so the cases in testChatTool be valid
	boolean paid;
	
	@ChatTool(value="Applies a discount to the invoice reducing the unit price of all its details by the given percentage. Use it when the user asks to apply a discount to an invoice", modifiesData=true)
	public void applyDiscount(BigDecimal percentage) {
		if (percentage.compareTo(new BigDecimal(50)) > 0) {
			throw new ValidationException("A discount greater than 50% is not allowed");
		}
		BigDecimal factor = BigDecimal.ONE.subtract(percentage.movePointLeft(2));
		BigDecimal sum = BigDecimal.ZERO;
		for (Detail detail: details) {
			detail.setUnitPrice(detail.getUnitPrice().multiply(factor));
			detail.setAmount(detail.getUnitPrice().multiply(new BigDecimal(detail.getQuantity())));
			sum = sum.add(detail.getAmount());
		}
		tax = sum.multiply(new BigDecimal(taxPercentage)).movePointLeft(2);
		total = sum.add(tax);
	}
	
}
