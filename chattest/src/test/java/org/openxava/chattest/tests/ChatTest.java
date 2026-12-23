package org.openxava.chattest.tests;

import org.openqa.selenium.*;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

/**
 * Tests for the chat functionality.
 * 
 * @author Javier Paniza
 */
public class ChatTest extends WebDriverTestBase {

    @Override
    protected boolean isHeadless() {
        return true;
    }

    @Override
    public void tearDown() throws Exception {
        if (isHeadless()) {
            super.tearDown();
        }
    }

    public ChatTest(String testName) {
        super(testName);
    }
    
    public void testConversationPersistenceAndPanelState() throws Exception {
        goModule("Customer");
        
        assertChatPanelHidden();
        openChatPanel();
        assertChatPanelVisible();

        sendChatMessage("How many customers are there?");
        String response = waitForChatResponse();
        assertTrue("Response should contain '9'", response.contains("9"));
        assertTrue("Response should contain 'customers'", response.toLowerCase().contains("customers"));
        
        goModule("Product");
        assertChatPanelVisible();
        
        assertChatPanelContains("How many customers are there?");
        
        sendChatMessage("List them");
        
        response = waitForChatResponse();
        assertTrue("Response should contain 'Wim Mertens', but was: " + response, response.contains("Wim Mertens"));
        assertTrue("Response should contain 'Xavier Corcobado'", response.contains("Javier Corcobado"));
        assertTrue("Response should contain 'Juanito Valderrama'", response.contains("Juanito Valderrama"));
        assertTrue("Response should contain 'John Cage'", response.contains("John Cage"));
        assertTrue("Response should contain 'Bill Gates'", response.contains("Bill Gates"));
        assertTrue("Response should contain 'Marissa Mayer'", response.contains("Marissa Mayer"));
        assertTrue("Response should contain 'Juan Antonio Cabrera López'", response.contains("Juan Antonio Cabrera López"));
        assertTrue("Response should contain 'Carlos Ann'", response.contains("Carlos Ann"));
        assertTrue("Response should contain 'Luigi Nono'", response.contains("Luigi Nono"));
        
        clickNewConversation();
        assertChatPanelNotContains("How many customers are there?");
        
        sendChatMessage("Show me the details of the first one");
        
        response = waitForChatResponse();
        assertFalse("Response should NOT contain 'Wim Mertens'", response.contains("Wim Mertens"));
        
        closeChatPanel();
        assertChatPanelHidden();
        
        goModule("Customer");
        assertChatPanelHidden();
        
        openChatPanelWithShowButton();
        assertChatPanelVisible();
    }

    // By now this test fails. We're waiting to solve it in a future release:
    // https://openxava.org/xavaprojects/o/OpenXava/m/Issue?detail=e378aa08ff954ce5aabf4adf17ae8107
    public void _testChatPanelContentVisibleAfterBrowserResize() throws Exception {
        setWindowWidth(1750);
        goModule("Customer");
        
        assertChatPanelVisible();
        assertChatPanelContentVisible();
        
        closeChatPanel();
        assertChatPanelHidden();
        
        openChatPanelWithShowButton();
        assertChatPanelVisible();
        assertChatPanelContentVisible();
        
        getDriver().manage().window().setSize(new Dimension(900, 850));
        Thread.sleep(300);
        
        assertChatPanelVisible();
        assertChatPanelContentVisible();
    }
    
    protected void openChatPanel() throws Exception {
        WebDriver driver = getDriver();
        WebElement chatButton = driver.findElement(By.id("module_header_chat_button"));
        if (chatButton.isDisplayed()) {
            chatButton.click();
            Thread.sleep(300); // Wait for animation
        }
    }
    
    protected void sendChatMessage(String message) throws Exception {
        openChatPanel();
        
        WebDriver driver = getDriver();
        WebElement chatInput = driver.findElement(By.id("chatInput"));
        chatInput.sendKeys(message);
        
        clickWhenInteractable(By.id("chatSendBtn"));
    }
    
    private void clickWhenInteractable(By by) {
        WebDriverWait wait = new WebDriverWait(getDriver(), Duration.ofSeconds(5));
        wait.ignoring(ElementNotInteractableException.class);
        wait.ignoring(StaleElementReferenceException.class);
        wait.until(ExpectedConditions.elementToBeClickable(by));
        wait.until(d -> {
            d.findElement(by).click();
            return true;
        });
    }
    
    protected String waitForChatResponse() throws Exception {
        WebDriver driver = getDriver();
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(60));
        wait.ignoring(StaleElementReferenceException.class);
        
        // Wait for typing indicator to disappear
        wait.until(ExpectedConditions.invisibilityOfElementLocated(By.id("typingIndicator")));
        
        // Get the last assistant message text, retrying on stale element
        String response = wait.until(d -> {
            List<WebElement> assistantMessages = d.findElements(
                By.cssSelector("#chatMessages .ox-chat-message.assistant .ox-chat-message-content"));
            if (assistantMessages.isEmpty()) {
                return null;
            }
            String text = assistantMessages.get(assistantMessages.size() - 1).getText();
            return text.isEmpty() ? null : text;
        });
        waitForUIRefresh();
        return response;
    }
    
    private void waitForUIRefresh() {
        WebDriverWait wait = new WebDriverWait(getDriver(), Duration.ofSeconds(10));
        wait.ignoring(StaleElementReferenceException.class);
        wait.until(d -> {
            WebElement loading = d.findElement(By.id("ox_chattest_" + getModule() + "__loading"));
            return !"true".equals(loading.getAttribute("value"));
        });
    }
    
    protected void assertChatPanelContains(String text) throws Exception {
        openChatPanel();
        WebDriver driver = getDriver();
        WebElement chatMessages = driver.findElement(By.id("chatMessages"));
        String content = chatMessages.getText();
        assertTrue("Chat panel should contain '" + text + "'", content.contains(text));
    }
    
    protected void assertChatPanelNotContains(String text) throws Exception {
        openChatPanel();
        WebDriver driver = getDriver();
        WebElement chatMessages = driver.findElement(By.id("chatMessages"));
        String content = chatMessages.getText();
        assertFalse("Chat panel should NOT contain '" + text + "'", content.contains(text));
    }
    
    protected void clickNewConversation() throws Exception {
        openChatPanel();
        WebElement button = getDriver().findElement(By.id("chatNewConversationBtn"));
        if (!button.isDisplayed()) {
            // The button is inside .ox-chat-header, hidden in the welcome state.
            // No visible button means no messages yet: it already is a new conversation
            return;
        }
        clickWhenInteractable(By.id("chatNewConversationBtn"));
        Thread.sleep(300);
    }
    
    protected void closeChatPanel() throws Exception {
        WebDriver driver = getDriver();
        WebElement hideButtonIcon = driver.findElement(By.cssSelector("#chat_panel_hide i"));
        hideButtonIcon.click();
        Thread.sleep(300);
    }
    
    protected void openChatPanelWithShowButton() throws Exception {
        WebDriver driver = getDriver();
        WebElement showButton = driver.findElement(By.id("chat_panel_show"));
        if (showButton.isDisplayed()) {
            showButton.click();
            Thread.sleep(300);
        }
    }
    
    protected void assertChatPanelVisible() throws Exception {
        WebDriver driver = getDriver();
        WebElement chatPanel = driver.findElement(By.id("chat_panel"));
        assertTrue("Chat panel should be visible", chatPanel.isDisplayed());
        
        WebElement headerButton = driver.findElement(By.id("module_header_chat_button"));
        assertFalse("module_header_chat_button should be hidden when panel is visible", headerButton.isDisplayed());
        
        WebElement showButton = driver.findElement(By.id("chat_panel_show"));
        assertFalse("chat_panel_show should be hidden when panel is visible", showButton.isDisplayed());
        
        WebElement hideButton = driver.findElement(By.id("chat_panel_hide"));
        assertTrue("chat_panel_hide should be visible when panel is visible", hideButton.isDisplayed());
    }
    
    protected void assertChatPanelContentVisible() {
        WebDriver driver = getDriver();
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(3));
        wait.ignoring(StaleElementReferenceException.class);
        try {
            wait.until(d -> 
                isElementVisibleWithSize(d.findElement(By.id("chat_panel_content"))) &&
                isElementVisibleWithSize(d.findElement(By.cssSelector("#chat_panel .ox-chat-container"))) &&
                isElementVisibleWithSize(d.findElement(By.cssSelector("#chat_panel .ox-chat-center-content"))) &&
                isElementVisibleWithSize(d.findElement(By.id("chatInput"))) &&
                isElementVisibleWithSize(d.findElement(By.id("chatSendBtn"))));
        } catch (TimeoutException e) {
            fail("Chat panel content should be visible and have size: " + getChatPanelContentState(driver));
        }
    }
    
    private boolean isElementVisibleWithSize(WebElement element) {
        Dimension size = element.getSize();
        return element.isDisplayed() && size.getWidth() > 0 && size.getHeight() > 0;
    }
    
    private String getChatPanelContentState(WebDriver driver) {
        StringBuilder result = new StringBuilder();
        appendElementState(driver, result, "#chat_panel");
        appendElementState(driver, result, "#chat_panel_content");
        appendElementState(driver, result, "#chat_panel .ox-chat-container");
        appendElementState(driver, result, "#chat_panel .ox-chat-center-content");
        appendElementState(driver, result, "#chatInput");
        appendElementState(driver, result, "#chatSendBtn");
        return result.toString();
    }
    
    private void appendElementState(WebDriver driver, StringBuilder result, String selector) {
        List<WebElement> elements = driver.findElements(By.cssSelector(selector));
        if (elements.isEmpty()) {
            result.append(selector).append("=not found; ");
            return;
        }
        WebElement element = elements.get(0);
        Dimension size = element.getSize();
        result.append(selector).
            append(" displayed=").append(element.isDisplayed()).
            append(" size=").append(size.getWidth()).append("x").append(size.getHeight()).
            append(" class=").append(element.getAttribute("class")).
            append(" style=").append(element.getAttribute("style")).
            append("; ");
    }

    public void testTabBaseConditionAppliedToChat_recordsNoInListRecognized_multilingual_chatNotHideModuleOnInit() throws Exception {
        setWindowWidth(1750); // In order chat will be shown on init
        goModule("Invoice");

        assertNotCoveredByChatPanel("ox_chattest_Invoice__modes");

        setConditionValue("2025", 0);
        execute("List.filter");
        assertListRowCount(3);
        
        sendChatMessage("Dime de que años tengo facturas");
        String response = waitForChatResponse();
        assertTrue("Response should contain '2021'", response.contains("2021"));
        assertTrue("Response should contain '2022'", response.contains("2022"));
        assertTrue("Response should contain '2023'", response.contains("2023"));
        assertTrue("Response should contain '2024'", response.contains("2024"));
        assertTrue("Response should contain '2025'", response.contains("2025"));
        assertFalse("Response should NOT contain '2020'", response.contains("2020"));
    }

    public void testUseJustUpdatedData_consultFieldsNotShownInList_queryDataFromAModuleNotOpenedYet() throws Exception {
        goModule("Customer");
        assertListRowCount(9);
        
        sendChatMessage("How many customers do I have?");
        String response = waitForChatResponse();
        assertTrue("Response should contain '9'", response.contains("9"));
        
        execute("CRUD.new");
        setValue("number", "66");
        setValue("name", "Test Customer");
        execute("CRUD.save");
        execute("Mode.list");
        assertListRowCount(10);

        sendChatMessage("How many customers do I have now?"); // The "now" is need so the LLM does not use its own memory
        response = waitForChatResponse();
        assertTrue("Response should contain '10'", response.contains("10"));
        
        execute("CRUD.deleteRow", "row=9");
        assertListRowCount(9);

        // Address is not displayed in list, but we can ask for it
        sendChatMessage("Give me the address of customer number 2");
        response = waitForChatResponse();
        assertTrue("Response should contain 'Calle de la Unión'", response.contains("Calle de la Unión"));

        // Products is other module, not opened yet, but we can ask for its data
        sendChatMessage("How many products do we have registered in the system?");
        response = waitForChatResponse();
        assertTrue("Response should contain '11'", response.contains("11"));
    }

    public void testConsultFieldsFromEmbeddableReferences() throws Exception {
        goModule("Product");
        // Ask just after opening the module at beginning, with other combinations could work
        // Weight is the second property of an embeddable (Features), because the first one always worked
        sendChatMessage("Tell me the weight of the BMW 330i");
        String response = waitForChatResponse();
        assertTrue("Response should contain '1500'", response.replace(",", "").contains("1500"));
    }

    public void testAccessElementCollectionData() throws Exception {
        goModule("Invoice");
        
        sendChatMessage("Tell me what products have been invoiced in invoice 2021/1");
        String response = waitForChatResponse();
        assertTrue("Response should contain 'XavaPro Enterprise'", response.contains("XavaPro Enterprise"));
        assertTrue("Response should contain 'Aprende OpenXava con muchos ejemplos'", response.contains("Aprende OpenXava con ejemplos"));
        
        clickNewConversation();
        
        sendChatMessage("What is the product that has been invoiced the most in all history? Inform me only of the product description and the total number of units invoiced.");
        response = waitForChatResponse();
        assertTrue("Response should contain 'Aprende OpenXava con ejemplos', but was: " + response, response.contains("Aprende OpenXava con ejemplos"));
        assertTrue("Response should contain '142', but was: " + response, response.contains("142"));
    }
    
    public void testModifyData() throws Exception {
        assertModifyNumberFromListAndDetail();
        assertModifyDate();
        assertModifyOnlyEditableFields();
    }
    
    private void assertModifyNumberFromListAndDetail() throws Exception {
        goModule("Product");
        
        assertValueInList(9, 1, "BMW 330i");
        assertValueInList(9, 2, "47,000.00");
        
        sendChatMessage("Update the price of the BMW 330i to 51k");
        waitForChatResponse();
        
        assertValueInList(9, 2, "51,000.00");
        
        execute("List.viewDetail", "row=9");
        assertValue("unitPrice", "51,000.00");
        
        clickNewConversation();
        sendChatMessage("Set the price to 47000");
        waitForChatResponse();
        
        assertValue("unitPrice", "47,000.00");
    }
    
    private void assertModifyDate() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        assertValueInList(0, 0, "2021");
        assertValueInList(0, 1, "1");
        assertValueInList(0, 2, "6/13/2021");
        
        sendChatMessage("Cambia la fecha de la factura 2021/1 al 15 de junio del 2021");
        waitForChatResponse();
        
        assertValueInList(0, 2, "6/15/2021");
        
        sendChatMessage("Change the date of invoice 2021/1 to June 13, 2021");
        waitForChatResponse();

        assertValueInList(0, 2, "6/13/2021");
    }
    
    private void assertModifyOnlyEditableFields() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        assertValueInList(0, 0, "1");
        assertValueInList(0, 1, "Wim Mertens");
        assertValueInList(0, 2, "");
        assertValueInList(0, 3, "Boomgaardstraat, 17");
        assertValueInList(0, 4, "Neerpelt");
        assertValueInList(0, 5, "Belgium");
        
        sendChatMessage("Set the address of customer 1 to 'Main Street, 100', the city to 'Brussels' and the country to 'Spain'");
        waitForChatResponse();
        
        assertValueInList(0, 3, "Main Street, 100");
        assertValueInList(0, 4, "Neerpelt");
        assertValueInList(0, 5, "Belgium");
        
        sendChatMessage("Set the address of customer 1 to 'Boomgaardstraat, 17'");
        waitForChatResponse();
        
        assertValueInList(0, 3, "Boomgaardstraat, 17");
    }
    
    public void testCreateData() throws Exception {
        assertCreateWithManualKey();
        assertCreateSeveralFromAnotherModule();
        assertCreateWithDefaultValues();
        assertCreateWithReference();
        assertCreateOnlyEditableFields();
        assertCreateInDetailModeDoesNotRefresh();
        assertCreateMissingRequired();
    }
    
    private void assertCreateWithManualKey() throws Exception {
        goModule("Customer");
        assertListRowCount(9);
        
        sendChatMessage("Create a new customer called JUAN");
        waitForChatResponse();
        Thread.sleep(500); // Wait for the list refresh
        
        assertListRowCount(10);
        assertValueInList(9, 0, "10");
        assertValueInList(9, 1, "JUAN");
        
        execute("CRUD.deleteRow", "row=9"); // To leave the database as it was
        assertListRowCount(9);
    }
    
    private void assertCreateSeveralFromAnotherModule() throws Exception {
        goModule("Customer");
        clickNewConversation();
        assertListRowCount(9);
        
        // We are in the Customer list, so the UI should not change
        sendChatMessage("Add 3 new product categories of your choice");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(9);
        
        goModule("Category");
        assertListRowCount(7);
        
        // Delete the 3 new categories, the ones that are not the original ones
        String[] originalCategories = { "Cars", "Bikes", "Software", "Books" };
        int rows = 7;
        for (int i = 0; i < rows; i++) {
            String name = getValueInList(i, 0);
            boolean original = false;
            for (String originalName : originalCategories) {
                if (originalName.equals(name)) original = true;
            }
            if (!original) {
                execute("CRUD.deleteRow", "row=" + i);
                i--; // Rows shift up after deletion
                rows--;
            }
        }
        assertListRowCount(4);
    }
    
    private void assertCreateWithDefaultValues() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        int year = java.time.LocalDate.now().getYear();
        
        sendChatMessage("Create a new invoice for customer number 1");
        waitForChatResponse();
        
        setConditionValue(String.valueOf(year), 0);
        execute("List.filter");
        assertListRowCount(1);
        
        execute("List.viewDetail", "row=0");
        java.time.LocalDate today = java.time.LocalDate.now();
        String expectedDate = today.getMonthValue() + "/" + today.getDayOfMonth() + "/" + today.getYear();
        assertValue("date", expectedDate);
        assertValue("taxPercentage", "21");
        
        execute("CRUD.delete"); // To leave the database as it was
        execute("Mode.list");
        clearListCondition();
    }
    
    private void assertCreateWithReference() throws Exception {
        goModule("Product");
        clickNewConversation();
        
        sendChatMessage("Create a new product with number 66, description TESTCAR, unit price 30000, in the Cars category and Available state");
        waitForChatResponse();
        
        setConditionValue("66", 0);
        execute("List.filter");
        assertListRowCount(1);
        assertValueInList(0, 1, "TESTCAR");
        
        execute("List.viewDetail", "row=0");
        assertDescriptionValue("category.id", "Cars");
        
        execute("CRUD.delete"); // To leave the database as it was
        execute("Mode.list");
        clearListCondition();
        assertListRowCount(10);
    }
    
    private void assertCreateOnlyEditableFields() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        // city is read-only, so it should not be set even if requested
        sendChatMessage("Create a new customer called PEDRO with city Madrid");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(10);
        execute("List.viewDetail", "row=9");
        assertValue("name", "PEDRO");
        assertValue("city", "");
        
        execute("CRUD.delete"); // To leave the database as it was
        execute("Mode.list");
        assertListRowCount(9);
    }
    
    private void assertCreateInDetailModeDoesNotRefresh() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        execute("List.viewDetail", "row=0");
        assertValue("name", "Wim Mertens");
        
        // Creating while in detail mode should not refresh/change the displayed record
        sendChatMessage("Create a new customer called MANUEL");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertValue("number", "1");
        assertValue("name", "Wim Mertens");
        
        execute("Mode.list");
        assertListRowCount(10);
        execute("CRUD.deleteRow", "row=9"); // To leave the database as it was
        assertListRowCount(9);
    }
    
    private void assertCreateMissingRequired() throws Exception {
        goModule("Product");
        clickNewConversation();
        
        // Not enough data, the chat should ask instead of creating
        sendChatMessage("Create a product");
        String response = waitForChatResponse();
        assertTrue("Response should ask for more data, but was: " + response, 
            response.toLowerCase().contains("price"));
        
        sendChatMessage("How many products do I have now?");
        response = waitForChatResponse();
        assertTrue("Response should contain '11' but was: " + response, response.contains("11"));
    }
    
    private void assertNotCoveredByChatPanel(String id) {
        WebDriver driver = getDriver();
        try {
            new WebDriverWait(driver, Duration.ofSeconds(2)).until(d -> {
                WebElement el = d.findElement(By.id(id));
                if (!el.isDisplayed()) return false;
                Long gap = (Long) ((JavascriptExecutor) d).executeScript(
                    "var rect = arguments[0].getBoundingClientRect();" +
                    "return window.innerWidth - rect.right;", el);
                return gap != null && gap >= 330;
            });
        } catch (TimeoutException e) {
            fail("Element '" + id + "' is not visible to the user: its right edge is too close to the window's right edge (less than 330px gap)");
        }
    }

    protected void assertChatPanelHidden() throws Exception {
        WebDriver driver = getDriver();
        WebElement chatPanel = driver.findElement(By.id("chat_panel"));
        assertFalse("Chat panel should be hidden", chatPanel.isDisplayed());
        
        WebElement headerButton = driver.findElement(By.id("module_header_chat_button"));
        assertTrue("module_header_chat_button should be visible when panel is hidden", headerButton.isDisplayed());
        
        WebElement showButton = driver.findElement(By.id("chat_panel_show"));
        assertTrue("chat_panel_show should be visible when panel is hidden", showButton.isDisplayed());
        
        WebElement hideButton = driver.findElement(By.id("chat_panel_hide"));
        assertFalse("chat_panel_hide should be hidden when panel is hidden", hideButton.isDisplayed());
    }
    
    private void assertFilterListByRemovedColumn() throws Exception {
        // 1. Go to Product module
        goModule("Product");
        
        // 2. Verify 10 rows in list
        assertListRowCount(10);
        int originalColumnCount = getListColumnCount();
        
        // 3. Ask to filter by price (unitPrice column is present)
        sendChatMessage("Show me the products that cost more than 1000");
        waitForChatResponse();
        Thread.sleep(500);
        
        // 4. Should filter the list to 5 rows
        assertListRowCount(5);
        
        // 5. Clear the list condition and verify 10 rows again
        clearListCondition();
        assertListRowCount(10);
        
        // 6. Remove the unitPrice column (column index 2)
        removeListColumn(2);
        assertListColumnCount(originalColumnCount - 1);
        
        // 7. New conversation and ask to filter by price (column no longer in list)
        clickNewConversation();
        sendChatMessage("Show me the products that cost more than 1000");
        String response = waitForChatResponse();
        Thread.sleep(500);
        
        // 8. List should still have 10 rows (filter not applied since column is removed)
        assertListRowCount(10);
        
        // 9. Chat response should contain Volvo and BMW but not IntelliJ and JRebel
        assertTrue("Response should contain 'Volvo'", response.contains("Volvo"));
        assertTrue("Response should contain 'BMW'", response.contains("BMW"));
        assertFalse("Response should NOT contain 'IntelliJ'", response.contains("IntelliJ"));
        assertFalse("Response should NOT contain 'JRebel'", response.contains("JRebel"));
        
        // 10. Restore columns
        execute("List.addColumns");
        execute("AddColumns.restoreDefault");
        assertListColumnCount(originalColumnCount);
    }

    public void testInvalidConditionIsReportedAsErrorNotAsEmptyResult() throws Exception {
        goModule("Customer");
        
        sendChatMessage("Call findEntitiesByCondition with entity Invoice and exactly this condition, " +
            "without changing it: ${date} = 2024. Do not retry and do not call any other tool. " +
            "If the tool fails or returns an error, reply only with the word FAILED. " +
            "If it returns no records, reply only with the word EMPTY.");
        String response = waitForChatResponse();
        
        assertTrue("Response should contain 'FAILED' but was: " + response, response.contains("FAILED"));
        assertFalse("Response should NOT contain 'EMPTY' but was: " + response, response.contains("EMPTY"));
    }
    
    public void testFilterList() throws Exception {
        assertFilterListInModule();
        assertFilterListInDetailModeReturnsInChat();
        assertFilterListFromDifferentModuleReturnsInChat();
        assertFilterByMultipleFields();
        assertFilterByDate();
        assertFilterFromCurrentDate();
        assertFilterWithComparators();
        assertFilterByDescriptionsList();
        assertFilterListByRemovedColumn();
    }
    
    private void assertFilterListInModule() throws Exception {
        goModule("Invoice");
        assertListRowCount(10);
        
        // Filter by year - should filter the visible list
        sendChatMessage("Filtra las facturas del año 2025");
        waitForChatResponse();
        Thread.sleep(500); // Wait for filter to apply
        
        assertListRowCount(3);
        assertValueInList(0, 0, "2025");
        assertValueInList(1, 0, "2025");
        assertValueInList(2, 0, "2025");
        
        // Clear filter
        sendChatMessage("Quita el filtro");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(10);
    }
    
    private void assertFilterListInDetailModeReturnsInChat() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        // Enter detail mode
        execute("List.viewDetail", "row=0");
        assertValue("year", "2021");
        
        // Ask to filter - should return data in chat since we're in detail mode
        sendChatMessage("Show me invoices from 2024");
        String response = waitForChatResponse();

        // Should contain data in the chat response, not filter the list
        assertTrue("Response should contain '2024'", response.contains("2024"));
        String digits = response.replaceAll("[.,\\s\\u00A0\\u202F]", "");
        assertTrue("Response should contain 'Carlos Ann' or '61710'", response.contains("Carlos Ann") || digits.contains("61710"));
        assertTrue("Response should contain 'Luigi Nono' or '62920'", response.contains("Luigi Nono") || digits.contains("62920"));
        
        // Go back to list mode
        execute("Mode.list");
    }
    
    private void assertFilterListFromDifferentModuleReturnsInChat() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        // Ask about invoices while in Customer module - should return in chat
        sendChatMessage("Show me invoices from year 2023");
        String response = waitForChatResponse();
        
        // Should contain invoice data in the chat
        assertTrue("Response should contain '2023'", response.contains("2023"));
        assertTrue("Response should contain 'Marissa Mayer' or 'Carlos Ann'", 
            response.contains("Marissa Mayer") || response.contains("Carlos Ann"));
    }
    
    private void assertFilterByMultipleFields() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        assertListRowCount(10);
        
        // Filter by year and customer
        sendChatMessage("Muestra las facturas del año 2025 del cliente John Cage");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(1);
        assertValueInList(0, 0, "2025");
        assertValueInList(0, 3, "John Cage");
        
        // Clear filter
        sendChatMessage("Limpia el filtro");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(10);
    }
    
    private void assertFilterByDate() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        assertListRowCount(10);
        
        // Filter by specific date
        sendChatMessage("Filter invoices with date 8/13/2024");
        waitForChatResponse();
        Thread.sleep(500);

        assertListRowCount(1);
        assertValueInList(0, 2, "8/13/2024");
        assertValueInList(0, 3, "Carlos Ann");
        assertValue("conditionValue___2", "8/13/2024");
        
        // Clear and filter by month
        clickNewConversation();
        sendChatMessage("Show invoices from August, from all years");
        waitForChatResponse();
        Thread.sleep(500);
        
        // Should show invoices from August (month 8): 8/13/2024, 8/11/2023, 8/17/2025
        assertListRowCount(3);
        
        // Clear filter
        sendChatMessage("Clear the filter");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(10);
    }
    
    private void assertFilterFromCurrentDate() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        // Relative dates can only be resolved if the chat knows the current date.
        // The question is built dynamically so it always targets 2025, the most
        // recent year with invoices in the test data: in 2026 it asks for
        // "last year", in 2027 for "2 years ago", in 2030 for "5 years ago",
        // and so on, so the filter always matches real rows whatever the year is.
        int invoicesYear = 2025; // The most recent year with invoices in the test data
        int yearsAgo = java.time.Year.now().getValue() - invoicesYear;
        String period = yearsAgo == 1 ? "last year" : yearsAgo + " years ago";
        sendChatMessage("Filter the invoices from " + period);
        waitForChatResponse();
        Thread.sleep(500);
        
        // The model can resolve it in two valid ways: filtering the year column
        // (first column) directly, or the date column (third) with the year comparator
        String yearFilter = getValue("conditionValue___0");
        String dateFilter = getValue("conditionValue___2");
        assertTrue("Year " + invoicesYear + " should be in the year or date filter, but year='"
                + yearFilter + "' and date='" + dateFilter + "'",
                yearFilter.equals(String.valueOf(invoicesYear)) || dateFilter.contains(String.valueOf(invoicesYear)));
        assertListRowCount(3); // The 3 invoices of 2025, the end-to-end proof whatever the column
        assertValueInList(0, 0, String.valueOf(invoicesYear));
        assertValueInList(1, 0, String.valueOf(invoicesYear));
        assertValueInList(2, 0, String.valueOf(invoicesYear));

        clearListCondition();
    }
    
    private void assertFilterWithComparators() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        assertListRowCount(10);
        
        // Filter with greater than comparator
        sendChatMessage("Muestra las facturas con total mayor a 60000");
        waitForChatResponse();
        Thread.sleep(500);
        
        // Should show invoices with total > 60000: 62920, 64657.56, 61710, 62920, 123420 = 5 invoices
        assertListRowCount(5);
        
        // Clear and filter with less than
        clickNewConversation();
        sendChatMessage("Filtra las facturas con total menor a 20000");
        waitForChatResponse();
        Thread.sleep(500);
        
        // Should show invoices with total < 20000: 15258.10, 6353.71, 17198.94 = 3 invoices
        assertListRowCount(3);
        
        // Clear filter
        sendChatMessage("Limpia el filtro");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(10);
    }

    private void assertFilterByDescriptionsList() throws Exception {
        goModule("Product");
        assertListRowCount(10);
        
        clickNewConversation();
        sendChatMessage("Show me all software products that are available");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(4);
        for (int i = 0; i < 4; i++) {
            assertValueInList(i, 3, "Software");
            assertValueInList(i, 4, "Available");
        }

        // Clear for next tests
        clearListCondition();
        assertListRowCount(10);
    }

    public void testOrderList() throws Exception {
        assertOrderListInModule();
        assertOrderKeepsFilter();
        assertShowAllOrderedDescending();
        assertLatestRecords();
        assertOrderListInDetailModeDoesNotChangeList();
        assertOrderByNotVisibleColumnFails();
    }
    
    private void assertOrderListInModule() throws Exception {
        goModule("Customer");
        assertListRowCount(9);
        assertValueInList(0, 1, "Wim Mertens"); // Default order by number
        
        sendChatMessage("Sort the customers by name");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertValueInList(0, 1, "Bill Gates");
        assertValueInList(8, 1, "Wim Mertens");
        
        sendChatMessage("Now in reverse order");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertValueInList(0, 1, "Wim Mertens");
        assertValueInList(8, 1, "Bill Gates");
        
        // The order is persisted in preferences, so we have to remove it
        sendChatMessage("Quita la ordenación");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertValueInList(1, 1, "Javier Corcobado"); // Back to order by number
    }
    
    private void assertOrderKeepsFilter() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        assertListRowCount(10);
        
        sendChatMessage("Filter the invoices of year 2025");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(3);
        
        sendChatMessage("Ordénalas por total descendente"); // In Spanish, to test multilingual
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(3); // Ordering does not clear the filter
        assertValueInList(0, 4, "123,420.00");
        assertValueInList(2, 4, "6,353.71");
        
        clearListCondition();
        sendChatMessage("Remove the sorting");
        waitForChatResponse();
        Thread.sleep(500);
    }
    
    private void assertShowAllOrderedDescending() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        sendChatMessage("Filter the invoices of year 2025 and sort them by date ascending");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(3);
        
        sendChatMessage("Show all but ordered descending");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertListRowCount(10); // "Todos" clears the filter, keeping the new order
        assertValueInList(0, 2, "9/10/2025"); // Descending by date, the current order column
        
        sendChatMessage("Clear the sort order");
        waitForChatResponse();
        Thread.sleep(500);
    }
    
    private void assertLatestRecords() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        sendChatMessage("Filter the latest invoices");
        waitForChatResponse();
        Thread.sleep(500);
        
        assertValueInList(0, 2, "9/10/2025");
        assertValueInList(1, 2, "8/17/2025");
        
        clearListCondition();
        sendChatMessage("Reset the ordering");
        waitForChatResponse();
        Thread.sleep(500);
    }
    
    private void assertOrderListInDetailModeDoesNotChangeList() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        execute("List.viewDetail", "row=0");
        assertValue("year", "2021");
        
        // Sorting in detail mode is not possible: the chat should explain it
        // (or show the data), never fail with a raw error
        sendChatMessage("Order the invoices by date descending");
        String response = waitForChatResponse();
        assertFalse("Response should not contain a raw error, but was: " + response,
            response.contains("ERROR"));
        
        execute("Mode.list");
        assertValueInList(0, 0, "2021"); // The list order did not change
    }
    
    private void assertOrderByNotVisibleColumnFails() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        // taxPercentage is not a visible column of the list
        sendChatMessage("Order by tax percentage");
        String response = waitForChatResponse();
        Thread.sleep(500);
        
        assertValueInList(0, 0, "2021"); // The list order did not change
        String lowerResponse = response.toLowerCase();
        assertTrue("Response should explain the problem, but was: " + response,
            lowerResponse.contains("iva") || lowerResponse.contains("tax") || lowerResponse.contains("vat"));
    }

    public void testGenerateReport() throws Exception {
        assertReportFromFilteredList();
        assertReportPdf();
        assertReportFromAnotherModule();
        assertOldReportLinkStillWorks();
        assertReportWithoutRecords();
        assertCanGenerateReportsQuestion();
    }
    
    public void testChatTool() throws Exception {
        assertChatToolInstanceMethod();
        assertChatToolFollowReferenceFromInvoice();
        assertChatToolRewordedQuestionAndRecordChange();
        assertChatToolInstanceMethodWithParams();
        assertChatToolStaticMethod();
        assertChatToolValidationError();
        assertChatToolModifiesData();
        assertChatToolEntityParameter();
        assertChatToolCurrentList();
        assertChatToolConditionIgnoresCase();
    }
    
    private void assertChatToolConditionIgnoresCase() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        // The country is stored as "Spain", the condition must match it ignoring case, as the list filter does
        sendChatMessage("What is the total balance of the customers whose country contains 'spa'?");
        String response = waitForChatResponse();
        
        assertResponseContainsAmount(response, "68151.18", "total balance");
    }
    
    private void assertChatToolInstanceMethod() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        // Javier Corcobado: invoice 2021/2 (54,450.00) is paid, invoice 2025/1 (6,353.71) unpaid
        // The balance adds an internal fee of 37.53, impossible to deduce from entity data: 6,391.24
        execute("List.viewDetail", "row=1");
        assertValue("number", "2");
        assertValue("name", "Javier Corcobado");
        
        sendChatMessage("What is the balance of this customer?");
        String response = waitForChatResponse();
        
        assertResponseContainsAmount(response, "6391.24", "balance");
        
        execute("Mode.list");
    }
    
    private void assertChatToolFollowReferenceFromInvoice() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        // Invoice 2024/1 of Carlos Ann: he has invoice 2023/2 (15,258.10) paid.
        // With the internal fee of 37.53 his balance is 61,747.53, not 76,968.10
        execute("List.viewDetail", "row=6");
        assertValue("year", "2024");
        assertValue("number", "1");
        
        sendChatMessage("How is the balance of this customer?");
        String response = waitForChatResponse();
        
        assertResponseContainsAmount(response, "61747.53", "balance");
        
        execute("Mode.list");
    }
    
    private void assertChatToolRewordedQuestionAndRecordChange() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        // Wording far from the @ChatTool description
        execute("List.viewDetail", "row=1");
        assertValue("name", "Javier Corcobado");
        
        sendChatMessage("What is our outstanding exposure with this customer?");
        String response = waitForChatResponse();
        
        assertResponseContainsAmount(response, "6391.24", "balance");
        
        // Another record in the same conversation
        // Wim Mertens: invoice 2021/1 (23,331.22) unpaid, plus the internal fee of 37.53: 23,368.75
        execute("Mode.list");
        execute("List.viewDetail", "row=0");
        assertValue("name", "Wim Mertens");
        
        sendChatMessage("And with this one?");
        response = waitForChatResponse();
        
        assertResponseContainsAmount(response, "23368.75", "balance");
        
        execute("Mode.list");
    }
    
    private void assertChatToolInstanceMethodWithParams() throws Exception {
        goModule("Product");
        clickNewConversation();
        
        // Learn OpenXava by example in 2025: 19 units in invoice 2025/1 (unpaid) + 12 in 2025/3 (paid)
        // The cash-basis rule gives 12, summing all visible details would give 31
        execute("List.viewDetail", "row=0");
        assertValue("description", "Learn OpenXava by example");
        
        sendChatMessage("How many units of this product were sold in 2025?");
        String response = waitForChatResponse();
        
        assertTrue("Response should contain '12', but was: " + response, response.contains("12"));
        assertTrue("Response should not contain '31' (the sum of all invoices), but was: " + response, !response.contains("31"));
        
        execute("Mode.list");
    }
    
    private void assertChatToolStaticMethod() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        // In 2025: John Cage has the highest visible total (123,420.00, unpaid),
        // but only Marissa Mayer has a collected invoice (17,198.94), hidden to entity tools
        sendChatMessage("Who was the best customer of 2025? Reply only with the customer's name");
        String response = waitForChatResponse();
        
        assertTrue("Response should contain 'Marissa Mayer', but was: " + response, response.contains("Marissa Mayer"));
        assertTrue("Response should not contain 'John Cage', but was: " + response, !response.contains("John Cage"));
    }
    
    private void assertChatToolValidationError() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        execute("List.viewDetail", "row=4");
        assertValue("year", "2023");
        assertValue("number", "1");
        
        sendChatMessage("Aplica un descuento del 80% a esta factura");
        String response = waitForChatResponse();
        
        assertTrue("Response should explain that the discount cannot be greater than 50%, but was: " + response,
            response.contains("50"));
        
        execute("Mode.list");
        // The invoice should not be modified
        assertValueInList(4, 4, "23,060.18");
    }
    
    private void assertChatToolModifiesData() throws Exception {
        goModule("Invoice");
        clickNewConversation();
        
        // Invoice 2023/1: total 23,060.18. With a 50% discount the total is 11,530.09
        execute("List.viewDetail", "row=4");
        assertValue("year", "2023");
        assertValue("number", "1");
        
        sendChatMessage("Apply a 50% discount to this invoice");
        waitForChatResponse();
        
        execute("Mode.list");
        assertValueInList(4, 4, "11,530.09");
        
        // Restore: a discount of -100% multiplies the prices by 2, the exact inverse
        execute("List.viewDetail", "row=4");
        sendChatMessage("Apply a -100% discount to this invoice");
        waitForChatResponse();
        
        execute("Mode.list");
        assertValueInList(4, 4, "23,060.18");
    }
    
    private void assertChatToolEntityParameter() throws Exception {
        goModule("Product");
        clickNewConversation();
        
        // Bill Gates has 44 units of XavaPro Enterprise in the paid invoice 2022/2.
        // The loyalty program gives 37 points per collected unit: 1,628
        execute("List.viewDetail", "row=3");
        assertValue("description", "XavaPro Enterprise");
        
        sendChatMessage("How many loyalty points has Bill Gates earned with this product?");
        String response = waitForChatResponse();
        
        assertTrue("Response should contain 1628 loyalty points, but was: " + response,
            Pattern.compile("(?<!\\d)1[.,\\s\\u00A0\\u202F]?628(?!\\d)").matcher(response).find());
        
        execute("Mode.list");
    }
    
    private void assertChatToolCurrentList() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        sendChatMessage("Filter the customers from Spain");
        waitForChatResponse();
        Thread.sleep(500);
        assertListRowCount(2);
        
        // Javier Corcobado 6,391.24 + Juanito Valderrama 61,747.53 + 12.41 collective query fee = 68,151.18
        sendChatMessage("What is the total balance of these customers?");
        String response = waitForChatResponse();
        
        assertResponseContainsAmount(response, "68151.18", "total balance");
        
        // Explicit condition different from the visible list: only Wim Mertens is from Belgium, 23,368.75 + 12.41 = 23,381.16
        sendChatMessage("And the total balance of the customers from Belgium?");
        response = waitForChatResponse();
        
        assertResponseContainsAmount(response, "23381.16", "total balance");
        
        clearListCondition();
        assertListRowCount(9);
    }
    
    private void assertReportFromFilteredList() throws Exception {
        goModule("Customer");
        clickNewConversation();
        assertListRowCount(9);
        
        sendChatMessage("Show me the customers from Spain");
        waitForChatResponse();
        Thread.sleep(500);
        assertListRowCount(2);
        assertValueInList(0, 1, "Javier Corcobado");
        assertValueInList(1, 1, "Juanito Valderrama");
        
        sendChatMessage("Generate an Excel");
        waitForChatResponse();
        
        String href = getLastMessageReportCardHref();
        assertNotNull("The last chat message should contain a report card", href);
        assertTrue("The report link should be an Excel, but was: " + href, href.contains(".xls"));
        assertTrue("The report link should contain 'chatReport', but was: " + href, href.contains("chatReport"));
        
        List<String> rows = downloadXlsRows(href);
        List<String> dataRows = rows.subList(1, rows.size()); // Skip the header
        assertEquals("The report should have the 2 rows of the filtered list, but was: " + rows, 2, dataRows.size());
        assertTrue("First row should be Javier Corcobado, but was: " + dataRows.get(0), dataRows.get(0).contains("Javier Corcobado"));
        assertTrue("Second row should be Juanito Valderrama, but was: " + dataRows.get(1), dataRows.get(1).contains("Juanito Valderrama"));
        
        clearListCondition();
        assertListRowCount(9);
    }
    
    private void assertReportPdf() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        // Real phrase from the demo log: the card must appear in this very
        // same response, proving the model did not ask for confirmation first
        sendChatMessage("genera en pdf");
        waitForChatResponse();
        
        String href = getLastMessageReportCardHref();
        assertNotNull("The last chat message should contain a report card (no confirmation asked)", href);
        assertTrue("The report link should be a PDF, but was: " + href, href.contains(".pdf"));
        
        Map<String, Object> file = downloadReport(href);
        assertNull("The download should not fail, but was: " + file.get("error"), file.get("error"));
        String contentType = (String) file.get("contentType");
        assertTrue("Content type should be application/pdf, but was: " + contentType, 
            contentType != null && contentType.contains("application/pdf"));
        byte[] content = Base64.getDecoder().decode((String) file.get("base64"));
        assertTrue("The file should start with %PDF", content.length > 4 
            && content[0] == '%' && content[1] == 'P' && content[2] == 'D' && content[3] == 'F');
    }
    
    private void assertReportFromAnotherModule() throws Exception {
        goModule("Customer");
        clickNewConversation();
        assertListRowCount(9);
        
        sendChatMessage("Generate an Excel with the invoices of year 2024");
        waitForChatResponse();
        
        String href = getLastMessageReportCardHref();
        assertNotNull("The last chat message should contain a report card", href);
        assertTrue("The report link should be an Excel, but was: " + href, href.contains(".xls"));
        
        List<String> rows = downloadXlsRows(href);
        List<String> dataRows = rows.subList(1, rows.size());
        assertEquals("The report should have the 2 invoices of 2024, but was: " + rows, 2, dataRows.size());
        for (String row : dataRows) {
            assertTrue("Each row should be of year 2024, but was: " + row, row.contains("2024"));
        }
        
        // The base condition of the @Tab of Invoice (year >= 2021) must be respected,
        // so all invoices are 11, not the 13 in the database (2020 has 2)
        sendChatMessage("Now an Excel with all the invoices");
        waitForChatResponse();
        
        href = getLastMessageReportCardHref();
        assertNotNull("The last chat message should contain a report card", href);
        rows = downloadXlsRows(href);
        dataRows = rows.subList(1, rows.size());
        assertEquals("The report should have the 11 invoices of 2021-2025 (base condition), but was: " + rows, 11, dataRows.size());
        for (String row : dataRows) {
            assertFalse("No row should be of year 2020, but was: " + row, row.contains("2020"));
        }
        
        assertListRowCount(9); // The Customer list did not change
    }
    
    private void assertOldReportLinkStillWorks() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        sendChatMessage("Generate an Excel of the customers");
        waitForChatResponse();
        assertNotNull("The last chat message should contain a report card", getLastMessageReportCardHref());
        
        sendChatMessage("Generate an Excel with the invoices of year 2024");
        waitForChatResponse();
        assertNotNull("The last chat message should contain a report card", getLastMessageReportCardHref());
        
        List<String> hrefs = getReportCardHrefs();
        assertTrue("There should be at least 2 report cards, but were: " + hrefs.size(), hrefs.size() >= 2);
        
        // The first link still returns the data of the first report
        List<String> rows = downloadXlsRows(hrefs.get(0));
        String allRows = rows.toString();
        assertTrue("The first report should contain the customers, but was: " + allRows, allRows.contains("Wim Mertens"));
        assertTrue("The first report should contain the customers, but was: " + allRows, allRows.contains("Luigi Nono"));
        
        List<String> rows2 = downloadXlsRows(hrefs.get(1));
        String allRows2 = rows2.toString();
        assertFalse("The second report should not contain the customers, but was: " + allRows2, allRows2.contains("Wim Mertens"));
    }
    
    private void assertReportWithoutRecords() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        int cardsBefore = getReportCardHrefs().size();
        
        // There are no customers in France in the test data
        sendChatMessage("Generate a PDF with the customers from France");
        String response = waitForChatResponse();
        
        assertNull("No report card should be produced without records", getLastMessageReportCardHref());
        assertEquals("No new report card should appear", cardsBefore, getReportCardHrefs().size());
        String lowerResponse = response.toLowerCase();
        assertTrue("The chat should tell there are no records, but was: " + response,
            lowerResponse.contains("no customer") || lowerResponse.contains("no record") 
            || lowerResponse.contains("there are no") || lowerResponse.contains("no data")
            || lowerResponse.contains("don't have any") || lowerResponse.contains("0 customer"));
    }
    
    private void assertCanGenerateReportsQuestion() throws Exception {
        goModule("Customer");
        clickNewConversation();
        
        sendChatMessage("Can you generate reports?");
        String response = waitForChatResponse();
        
        String lowerResponse = response.toLowerCase();
        assertTrue("Response should mention PDF, but was: " + response, lowerResponse.contains("pdf"));
        assertTrue("Response should mention Excel, but was: " + response, lowerResponse.contains("excel"));
        assertNull("No report card should be produced for a plain question", getLastMessageReportCardHref());
    }
    
    private void assertResponseContainsAmount(String response, String amount, String label) {
        assertTrue("Response should contain the " + label + " " + amount + ", but was: " + response,
            containsAmount(response, amount));
    }

    private boolean containsAmount(String response, String amount) {
        int decimalSeparator = amount.indexOf('.');
        String integerPart = amount.substring(0, decimalSeparator);
        String decimalPart = amount.substring(decimalSeparator + 1);
        StringBuilder groupedIntegerPart = new StringBuilder();
        int firstGroupLength = integerPart.length() % 3;
        if (firstGroupLength == 0) firstGroupLength = 3;
        groupedIntegerPart.append(integerPart, 0, firstGroupLength);
        for (int i = firstGroupLength; i < integerPart.length(); i += 3) {
            groupedIntegerPart.append("[.,\\s\\u00A0\\u202F]");
            groupedIntegerPart.append(integerPart, i, i + 3);
        }
        String regex = "(?<!\\d)(?:" + integerPart + "|" + groupedIntegerPart + ")" +
            "[.,]" + decimalPart + "(?!\\d)";
        return Pattern.compile(regex).matcher(response).find();
    }

    private String getLastMessageReportCardHref() {
        List<WebElement> messages = getDriver().findElements(
            By.cssSelector("#chatMessages .ox-chat-message.assistant"));
        if (messages.isEmpty()) return null;
        List<WebElement> links = messages.get(messages.size() - 1).findElements(
            By.cssSelector("a[href*='chatReport=']"));
        if (links.isEmpty()) return null;
        return links.get(links.size() - 1).getAttribute("href");
    }
    
    private List<String> getReportCardHrefs() {
        List<WebElement> links = getDriver().findElements(
            By.cssSelector("#chatMessages a[href*='chatReport=']"));
        List<String> hrefs = new ArrayList<>();
        for (WebElement link : links) {
            hrefs.add(link.getAttribute("href"));
        }
        return hrefs;
    }
    
    private List<String> downloadXlsRows(String href) throws Exception {
        Map<String, Object> file = downloadReport(href);
        assertNull("The download should not fail, but was: " + file.get("error"), file.get("error"));
        byte[] content = Base64.getDecoder().decode((String) file.get("base64"));
        List<String> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (HSSFWorkbook workbook = new HSSFWorkbook(new ByteArrayInputStream(content))) {
            Sheet sheet = workbook.getSheetAt(0);
            for (Row row : sheet) {
                StringBuilder sb = new StringBuilder();
                for (int c = 0; c < row.getLastCellNum(); c++) {
                    if (c > 0) sb.append(" | ");
                    sb.append(formatter.formatCellValue(row.getCell(c)));
                }
                if (sb.toString().trim().replace("|", "").trim().length() > 0) {
                    rows.add(sb.toString());
                }
            }
        }
        assertTrue("The xls should have a header and at least one data row, but was: " + rows, rows.size() > 1);
        return rows;
    }
    
    private Map<String, Object> downloadReport(String href) throws Exception {
        String script =
            "var callback = arguments[arguments.length - 1];" +
            "fetch(arguments[0], {credentials: 'same-origin'})" +
            "  .then(function(r) { return r.arrayBuffer().then(function(buf) {" +
            "    var bytes = new Uint8Array(buf);" +
            "    var binary = '';" +
            "    var chunk = 8192;" +
            "    for (var i = 0; i < bytes.length; i += chunk) {" +
            "      binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));" +
            "    }" +
            "    callback({contentType: r.headers.get('content-type') || '', base64: btoa(binary)});" +
            "  }); })" +
            "  .catch(function(e) { callback({error: String(e)}); });";
        Object result = ((JavascriptExecutor) getDriver()).executeAsyncScript(script, href);
        assertTrue("downloadReport should return a map, but was: " + result, result instanceof Map);
        return (Map<String, Object>) result;
    }

}
