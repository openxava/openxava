package org.openxava.chattest.tests;

import junit.framework.TestCase;
import org.apache.commons.logging.Log;
import org.junit.After;
import org.junit.Before;
import org.openqa.selenium.*;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.openxava.util.Is;
import org.openxava.util.XavaResources;
import org.openxava.web.Ids;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
/**
 * Base class to test using Selenium WebDriver
 * 
 * @author Javier Paniza
 */
abstract public class WebDriverTestBase extends TestCase {
    
    public WebDriverTestBase(String testName) {
        super(testName);
    }
    
    public WebDriverTestBase() {
        super();
    }
    
    private boolean headless = true; 
    private String module;
    private WebDriver driver;
    
    protected String getLang() { 
        return "en";
    }
    
    @Before
    public void setUp() throws Exception { 
    	driver = null;
    }

    @After
    public void tearDown() throws Exception {
        if (driver != null) driver.quit();
    }
    
    /**
     * Resets user preferences by accessing the resetPreferences page
     */
    protected void resetPreferences() throws Exception {
        WebDriver driver = getDriver();
        driver.get("http://localhost:8080/chattest/xava/resetPreferences?zxy=HOljkso83");
    }
    
    protected WebDriver createWebDriver(String lang) {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--remote-allow-origins=*");
        options.addArguments("--accept-lang=" + lang);
        options.addArguments("--lang=" + lang);
        options.addArguments("--disable-search-engine-choice-screen");
        options.addArguments("--window-size=900,850");
        if (isHeadless()) {
            options.addArguments("--headless");
            options.addArguments("--disable-gpu");
        }
        return new ChromeDriver(options);
   }
    
    protected void changeLanguage(String lang) throws Exception {
        tearDown();
        driver = createWebDriver(lang);
    }
    
    protected String getModule() {
        return this.module;
    }
    
    protected WebDriver getDriver() {
    	if (driver == null) driver = createWebDriver(getLang());
        return driver;
    }
        
    protected void setDriver(WebDriver driver) {
        this.driver = driver;
    }

    protected void setWindowWidth(int width) {
        getDriver().manage().window().setSize(new Dimension(width, 850));
    }
    
    protected void wait(WebDriver driver) throws Exception {
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofMillis(300)); // 100 is too short, at least 300
        try {
            wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("xava_loading")));
        }
        catch (Exception ex) {
        }
        wait = new WebDriverWait(driver, Duration.ofSeconds(10)); 
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("xava_loading"))); //sometimes this code cause error in calendar, reset db and run again test
    }
    
    protected void wait(WebDriver driver, By expectedElement) { 
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(3)); 
        wait.until(ExpectedConditions.visibilityOfElementLocated(expectedElement));		
    }
    
    protected void wait(WebDriver driver, WebElement expectedElement, boolean visible) {
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(3));
        if (visible) {
            wait.until(ExpectedConditions.visibilityOf(expectedElement));
        } else {
            wait.until(ExpectedConditions.invisibilityOf(expectedElement));
        }
    }

    protected void acceptInDialogJS(WebDriver driver) throws Exception {
        //use it after verifying that the test works well. 
        //it helps to avoid errors when starting the browser with the module.
        //can use too for click Accept case.
        try {
            Alert alert = driver.switchTo().alert();
            alert.accept();
            alert.dismiss();
            wait(driver);
        } catch(NoAlertPresentException e) {
        }
    }
    
    protected void execute(String action) throws Exception {
        executeWithoutArg(this.module, action);
    }
    
    protected void execute(String action, String arguments) throws Exception {
        executeWithArg(module, action, arguments);
    }
    
    protected void executeWithoutArg(String moduleName, String action) throws Exception {
        String[] actionS = action.split("\\.");
        WebElement button = driver.findElement
                (By.id("ox_chattest_" + moduleName + "__" + actionS[0] + "___" + actionS[1]));
        try {
            button.click();
        } catch (ElementNotInteractableException ex) { // Includes ElementClickInterceptedException
            // The chat panel can overlay the button bar, use JS click as fallback
            JavascriptExecutor executor = (JavascriptExecutor) driver;
            executor.executeScript("arguments[0].click();", button);
        }
        acceptInDialogJS(driver);
        wait(driver);
        //if back to CalendarView, need add another wait after this method
        //waitCalendarEvent(driver);
    }
    
    protected void executeWithArg(String moduleName, String action, String arguments) throws Exception { 
        try { 
            WebElement button = driver.findElement(By.cssSelector("a[data-action='" + action + "'][data-argv='" + arguments + "']"));
            try {
                button.click();
                acceptInDialogJS(driver);
                wait(driver);
            } catch (ElementNotInteractableException ex) {
                JavascriptExecutor executor = (JavascriptExecutor) driver;
                executor.executeScript("arguments[0].click();", button);
                wait(driver); 
            }
        }
        catch (NoSuchElementException ex) {
            if (arguments.startsWith(",")) throw ex;
            executeWithArg(moduleName, action, "," + arguments);
        }
    }
    
    protected void clickOnButtonWithId(String id) throws Exception {
        WebElement button = driver.findElement(By.id(id));
        button.click();
        wait(driver);
    }

    protected void clickOnSectionWithChildSpanId(String id) throws Exception {
        WebElement span = driver.findElement(By.id(id));
        WebElement a = span.findElement(By.xpath(".."));
        a.click();
        wait(driver);
    }

    protected boolean isHeadless() {
        return headless;
    }

    protected void setHeadless(boolean headless) {
        this.headless = headless;
    }
    
    protected void blur(WebElement element) {
        JavascriptExecutor js = (JavascriptExecutor) driver;
        js.executeScript("arguments[0].blur();", element);
    }
    
    protected void goModule(String module) throws Exception {
    	if (driver == null) driver = createWebDriver(getLang());
        driver.get("http://localhost:8080/chattest/m/" + module);
        acceptInDialogJS(driver);
        wait(driver);
        this.module = module;
        //this.driver = driver;
    }
    
    protected void moveToListView() throws Exception {
        WebElement tabList = driver.findElement(By.cssSelector(".mdi.mdi-table-large"));
        WebElement tabListParent = tabList.findElement(By.xpath(".."));
        String title = tabListParent.getAttribute("class");
        if (!(title != null && title.equals("xava_action ox-selected-list-format"))) {
            tabList.click();
        }
        wait(driver);
    }
    
    protected void assertListColumnCount(int expectedColumnCount) {
        assertCollectionColumnCount("list", expectedColumnCount);
    }
    
    protected void assertCollectionColumnCount(String collection, int expectedColumnCount) {
        assertEquals(expectedColumnCount, getCollectionColumnCount(collection));
    }
    
    protected int getListColumnCount() {
        return getCollectionColumnCount("list");
    }
    
    protected int getCollectionColumnCount(String collection) {
        int columnCount = getTable(collection).findElement(By.tagName("tr")).findElements(By.tagName("th")).size();
        return columnCount - 2;
    }

    protected void assertListRowCount(int expectedRowCount) {
        assertEquals(expectedRowCount, getListRowCount(driver));
    }
    
    protected int getListRowCount(WebDriver driver) { 
        return getCollectionRowCount("list") - 2;
    }
    
    protected void assertCollectionRowCount(String collection, int expectedRowCount) {
        assertEquals(expectedRowCount, getCollectionRowCount(collection));
    }
    
    protected int getCollectionRowCount(String collection) { 
        int rowCount = getTable(collection).findElements(By.tagName("tr")).size();
        return rowCount - 1;
    }
    
    private WebElement getTable(String collection) { 
        return driver.findElement(By.id("ox_chattest_" + module + "__" + collection));
    }
    
    protected void assertValueInList(int row, int column, String expectedValue) throws Exception { 
    	String actualValue = null;
    	for (int c = 0; c < 20; c++) {
    		try {
    			actualValue = getValueInList(row, column);
    			if (Is.equal(actualValue, expectedValue)) return;
    		} catch (StaleElementReferenceException ex) {
    		}
			Thread.sleep(100);
    	}
    	assertEquals(expectedValue, actualValue);
    }
    
    protected void assertValueInCollection(String collection, int row, int column, String expectedValue) {
        assertEquals(expectedValue, getValueInCollection(collection, row, column));				
    }
    
    protected String getValueInList(int row, int column) { // Duplicated with DescriptionsListTest, refactoring pending
        return getValueInCollection("list", row + 1, column);
    }
    
    protected String getValueInCollection(String collection, int row, int column) { // Duplicated with DescriptionsListTest, refactoring pending
        return getCell(collection, row + 1, column).getText().trim();
    }
    
    private WebElement getCell(String collection, int row, int column) { // Duplicated with DescriptionsListTest, refactoring pending
        WebElement tableRow = getTable(collection).findElements(By.tagName("tr")).get(row);
        String cellType = row == 0?"th":"td";
        List<WebElement> cells = tableRow.findElements(By.tagName(cellType));		
        return cells.get(column + 2);
    }
    
    protected void assertLabelInList(int column, String expectedLabel) { 
        assertLabelInCollection("list", column, expectedLabel);
    }
    
    protected void assertLabelInCollection(String collection, int column, String expectedLabel) {
        String label = getHeader(collection, column).getText().trim();
        assertEquals(expectedLabel, label);
    }
    
    protected WebElement getHeader(String collection, int column) {
        return getCell(collection, 0, column);
    }
    
    protected void moveColumn(int sourceColumn, int targetColumn) throws Exception {
        moveColumn( "list", sourceColumn, targetColumn);
    }
    
    protected void moveColumn(String collection, int sourceColumn, int targetColumn) throws Exception {
        WebElement handle = getHeader(collection, sourceColumn).findElement(By.className("xava_handle")); 
        String classTargetPoint = sourceColumn > targetColumn?"xava_handle":"mdi-close-circle";
        WebElement targetPoint = getHeader(collection, targetColumn).findElement(By.className(classTargetPoint));
        Actions actions = new org.openqa.selenium.interactions.Actions(driver);
        actions.dragAndDrop(handle, targetPoint).build().perform();
        wait(driver);
    }
    
    protected void removeColumn(int columnIndex) throws Exception {
        removeColumn("list", columnIndex);
    }
    
    protected void removeColumn(String collection, int columnIndex) throws Exception {
        WebElement removeButton = getHeader(collection, columnIndex).findElement(By.className("mdi-close-circle"));
        removeButton.click();
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofMillis(1000));
        wait.until(ExpectedConditions.invisibilityOf(removeButton));
        wait(driver);
    }
    
    protected void removeListColumn(int columnIndex) throws Exception {
        WebElement customizeBtn = driver.findElement(By.id("ox_chattest_" + module + "__customize_list"));
        customizeBtn.click();
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(5));
        WebElement removeColumnBtn = wait.until(ExpectedConditions.visibilityOfElementLocated(
            By.cssSelector("a.xava_remove_column[data-column='ox_chattest_" + module + "__list_col" + columnIndex + "']")));
        removeColumnBtn.click();
        Thread.sleep(500);
        wait(driver);
    }
    
    protected void assertDescriptionValue(String name, String value) { 
        assertEquals(XavaResources.getString("unexpected_value", name), value, getDescriptionValue(name));		
    }
    
    protected String getDescriptionValue(String name) {		
        WebElement input = driver.findElement(By.name(Ids.decorate("chattest", module, name + "__DESCRIPTION__")));
        return input.getAttribute("value");
    }
    
    protected void assertValue(String name, String value) throws Exception {
    	String actualValue = getValue(name);
    	int c=0;
    	while (!Is.equal(actualValue, value)) {
    		if (c++ > 20) assertEquals(XavaResources.getString("unexpected_value", name), value, actualValue);
			Thread.sleep(100);
			actualValue = getValue(name);
    	}
    }
    
    protected String getValue(String name) {
        WebElement input = driver.findElement(By.id(Ids.decorate("chattest", module, name)));
        return input.getAttribute("value");
    }
    
    protected String getText(String name) {
        WebElement input = driver.findElement(By.id(Ids.decorate("chattest", module, name)));
        return input.getText();
    }
    
    protected void setValue(String name, String value) throws Exception {
        WebElement input = driver.findElement(By.id(Ids.decorate("chattest", module, name)));
        input.clear();
        input.sendKeys(value);	
    }
    
    protected void assertNoErrors() {
        WebElement errors = driver.findElement(By.id("ox_chattest_" + module + "__errors"));
        assertEquals(XavaResources.getString("unexpected_messages", "Errors"), "", errors.getText());
    }
    
    protected void assertErrors() {
        //for one error
        WebElement errors = driver.findElement(By.id("ox_chattest_" + module + "__errors"));
        WebElement errorsElement = errors.findElement(By.cssSelector(".ox-errors"));
        boolean isVisibleAndHasText = errorsElement.isDisplayed() && !errorsElement.getText().trim().isEmpty();
        assertTrue(isVisibleAndHasText);
    }
    
    protected void clearListCondition() throws Exception{
        driver.findElement(By.id("ox_chattest_" +  module + "__xava_clear_condition")).click();
        wait(driver);
    }

    protected void setConditionValue(String value, int column) {
        driver.findElement(By.id("ox_chattest_" + module + "__conditionValue___" + String.valueOf(column))).sendKeys(value); 		
    }
    
    protected void setConditionComparator(String value, int column) throws Exception {
        WebElement selectCondition = driver.findElement(By.id("ox_chattest_" + module + "__conditionComparator___" + String.valueOf(column)));
        Select select = new Select(selectCondition);
        boolean b = select.getFirstSelectedOption().getText().equals(value);
        select.selectByVisibleText(value);
        wait(driver);
        if (b) execute("List.filter");
    }
    
    protected void resetModule(WebDriver driver) throws Exception {
        driver.quit();
        WebDriver newDriver = createWebDriver("en");
        this.driver = newDriver;
        goModule(module);
    }
    
    protected void assertMessage(String expectedMessage, Log log) { 
        Collection<WebElement> messages = getDriver().findElements(By.cssSelector(".ox-messages .ox-message-box"));
        StringBuffer producedMessages = new StringBuffer();
        for (WebElement message: messages) {
            String messageText = message.getText().trim();
            if (messageText.equals(expectedMessage)) return;
            producedMessages.append(messageText);
            producedMessages.append('\n');
        }
        log.error(XavaResources.getString("messages_produced", producedMessages));
        fail(XavaResources.getString("message_not_found", expectedMessage)); 
    }
    
    protected void assertMessage(String expectedMessage) {
        List<WebElement> messages = getDriver().findElements(By.className("ox-message-box"));
        assertEquals(expectedMessage, messages.get(messages.size()-1).getText());
    }
    
    protected void assertNoMessages() {
        List<WebElement> messages = getDriver().findElements(By.className("ox-message-box"));
        assertTrue(messages.isEmpty());
    }
}
