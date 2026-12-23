package org.openxava.annotations;

import java.lang.annotation.*;

/**
 * Exposes the method as a tool for the AI chat, so the chat can use your
 * business logic written in Java instead of inferring it from the data. <br>
 * 
 * Applies to methods of entities. It can be an instance method, to calculate
 * something from the current record, or a static method, for queries that
 * cross several records or modules.<p>
 * 
 * Example of instance method:
 * <pre>
 * &nbsp;@ChatTool("Balance of the customer according to the accounts receivable rules of the company")
 * &nbsp;public BigDecimal calculateBalance() {
 * &nbsp;    ...
 * &nbsp;}
 * </pre>
 * 
 * Example of static method:
 * <pre>
 * &nbsp;@ChatTool("Products that need to be replenished according to sales, stock and lead time")
 * &nbsp;public static Collection&lt;Product&gt; getProductsToReplenish() {
 * &nbsp;    ...
 * &nbsp;}
 * </pre>
 * 
 * The text of the annotation is sent to the AI as the description of the tool,
 * so write it in English, explaining what the method calculates and when to
 * use it.<p>
 * 
 * The parameters of the method can be of simple types (String, numbers,
 * boolean), dates, enums, references to other entities or collections of
 * entities. The AI sees the real names of the parameters if the code is
 * compiled with the {@code -parameters} option of the Java compiler, otherwise
 * it sees them as arg0, arg1, etc.<p>
 * 
 * The methods are executed against the data stored in the database, not the
 * data of the user interface not yet saved.<br>
 * 
 * @since 8.1
 * @author Javier Paniza
 */

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ChatTool {
	
	/**
	 * Description of the tool sent to the AI: what it calculates and when
	 * it should be used. Write it in English.
	 */
	String value();
	
	/**
	 * If true the method modifies data. In this case it is only available
	 * when modifying data from the chat is allowed (chatModifyDataAvailable
	 * in xava.properties), the changes are committed and the user interface
	 * is refreshed. By default false: the method is executed in read-only
	 * mode and any change it does is rolled back.
	 */
	boolean modifiesData() default false;
	
}
