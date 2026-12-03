package org.openxava.actions;

import org.apache.commons.logging.*;
import org.openxava.jpa.*;
import org.openxava.util.*;

/**
 * @author Javier Paniza
 */

public class GenerateReportAction extends TabBaseAction implements IForwardAction { 

	private static Log log = LogFactory.getLog(GenerateReportAction.class);
	private String type;

	public void execute() throws Exception {
		if (!("pdf".equals(getType()) || "csv".equals(getType()) || "xls".equals(getType()))) {
            throw new XavaException("report_type_not_supported", getType(), "pdf, csv, xls");
        }
		getRequest().getSession().setAttribute("xava_reportTab", getTab());	
		
		if (!Is.emptyString(XPersistence.getDefaultSchema())) {
			getRequest().getSession().setAttribute("xava_jpaDefaultSchemaTab", XPersistence.getDefaultSchema());
		}
	}
	
	public boolean inNewWindow() {
		return true; 
	}

	public String getForwardURI() {
		return "/xava/list." + getType() + 
			"?application=" + getRequest().getParameter("application") +
			"&module=" + getRequest().getParameter("module") +
			"&time=" + System.currentTimeMillis();
	}

	public String getType() {
		return type;
	}

	public void setType(String string) {
		type = string;
	}

}
