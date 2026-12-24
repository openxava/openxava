/*
 * NaviOX. Navigation and security for OpenXava applications.
 * Copyright 2014 Javier Paniza Lucas
 *
 * License: Apache License, Version 2.0.	
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * License: GNU Lesser General Public License (LGPL), version 2.1 or later.
 * See the lgpl.txt file in the root directory or <http://www.gnu.org/licenses/lgpl-2.1.html>.
 */

package com.openxava.naviox.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;

import org.apache.commons.logging.*;
import org.openxava.annotations.*;
import org.openxava.util.*;

import com.openxava.naviox.impl.*;
import com.openxava.naviox.util.*;

/**
 *
 * @since 5.4
 * @author Javier Paniza
 */

@MappedSuperclass
public class Configuration implements java.io.Serializable {
	
	private static Log log = LogFactory.getLog(Configuration.class);
	private static Configuration instance;
	
	@Id @Hidden
	private int id;
	
	@Max(30)
	@LabelFormat(LabelFormatType.NORMAL)
	private int passwordMinLength;
	
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(name="forceLetterAndNumbersInPasswd", length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean forceLetterAndNumbersInPassword;

	/** @since 7.6 */
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(name="forceUpperAndLowerCaseInPasswd", length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean forceUpperAndLowerCaseInPassword;

	/** @since 7.6 */
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(name="forceSpecialCharactersInPasswd", length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean forceSpecialCharactersInPassword;
	
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean recentPasswordsNotAllowed; 
	
	@Max(999)
	@LabelFormat(LabelFormatType.NORMAL)
	private int forceChangePasswordDays;
	
	@Max(999)
	@LabelFormat(LabelFormatType.NORMAL)
	private int lockSessionMinutes;
	
	@Max(999)
	@LabelFormat(LabelFormatType.NORMAL)
	private int loginAttemptsBeforeLocking; 
	
	@Max(999)
	@Column(name="inactiveDaysBeforeDisUser") 
	@LabelFormat(LabelFormatType.NORMAL)
	private int inactiveDaysBeforeDisablingUser;
	
	/** @since 7.4 */
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean allowSeveralSessionsPerUser;   	
	
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'Y'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean guestCanCreateAccount;  
	
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(name="guestCanCreateAccountInOrgs", length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'Y'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean guestCanCreateAccountInOrganizations;  
	
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(name="sharedUsersBetweenOrgs", length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean sharedUsersBetweenOrganizations;
	
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean useEmailAsUserName; 
	
	/** @since 6.6 */
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean caseSensitiveUserName;
	
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean privacyPolicyOnSignUp; 
	
	/** @since 8.0 */
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean autoGenerateAPI;

	/** @since 8.1 */
	@Convert(converter = org.openxava.jpa.converters.YesNoConverter.class)
	@Column(length=1, nullable=false) @org.hibernate.annotations.ColumnDefault("'N'")
	@LabelFormat(LabelFormatType.NORMAL)
	private boolean publishOpenAPI;

	/** @since 8.0 */
	@Column(length=500)
	@LabelFormat(LabelFormatType.NORMAL)
	private String apiAllowedOrigins;
	

	@Hidden
	public int getLockSessionMilliseconds() {  
		// Negative minutes are treated as seconds, a trick for testing purposes
		return lockSessionMinutes > 0?lockSessionMinutes * 60000:lockSessionMinutes * -1000; 
	}
	
	
	public static Configuration getInstance() {
		if (instance == null) {
			try {
				IConfigurationFactory factory = (IConfigurationFactory) Class.forName(NaviOXPreferences.getInstance().getConfigurationFactoryClass()).newInstance();
				instance = factory.create();
			} 
			catch (Exception ex) {
				log.warn(XavaResources.getString("factory_create_error", "Configuration"), ex);
				throw new XavaException("factory_create_error", "Configuration");
			}
		}
		return instance;
	}
	
	public static void resetInstance() {
		instance = null;
	}
	
	@PrePersist
	private void prePersist() {
		id = 1;
	}

	public int getPasswordMinLength() {
		return passwordMinLength;
	}

	public void setPasswordMinLength(int passwordMinLength) {
		this.passwordMinLength = passwordMinLength;
	}

	public int getId() {
		return id;
	}


	public void setId(int id) {
		this.id = id;
	}

	public boolean isForceLetterAndNumbersInPassword() {
		return forceLetterAndNumbersInPassword;
	}

	public void setForceLetterAndNumbersInPassword(
			boolean forceLetterAndNumbersInPassword) {
		this.forceLetterAndNumbersInPassword = forceLetterAndNumbersInPassword;
	}

	public boolean isRecentPasswordsNotAllowed() {
		return recentPasswordsNotAllowed;
	}

	public void setRecentPasswordsNotAllowed(boolean recentPasswordsNotAllowed) {
		this.recentPasswordsNotAllowed = recentPasswordsNotAllowed;
	}

	public int getForceChangePasswordDays() {
		return forceChangePasswordDays;
	}

	public void setForceChangePasswordDays(int forceChangePasswordDays) {
		this.forceChangePasswordDays = forceChangePasswordDays;
	}
	
	public int getLockSessionMinutes() {
		return lockSessionMinutes;
	}

	public void setLockSessionMinutes(int lockSessionMinutes) {
		this.lockSessionMinutes = lockSessionMinutes;
	}


	public int getLoginAttemptsBeforeLocking() {
		return loginAttemptsBeforeLocking;
	}


	public void setLoginAttemptsBeforeLocking(int loginAttemptsBeforeLocking) {
		this.loginAttemptsBeforeLocking = loginAttemptsBeforeLocking;
	}


	public int getInactiveDaysBeforeDisablingUser() {
		return inactiveDaysBeforeDisablingUser;
	}


	public void setInactiveDaysBeforeDisablingUser(
			int inactiveDaysBeforeDisablingUser) {
		this.inactiveDaysBeforeDisablingUser = inactiveDaysBeforeDisablingUser;
	}


	public boolean isGuestCanCreateAccount() {
		return guestCanCreateAccount;
	}


	public void setGuestCanCreateAccount(boolean guestCanCreateAccount) {
		this.guestCanCreateAccount = guestCanCreateAccount;
	}
	
	public boolean isGuestCanCreateAccountInOrganizations() {
		return guestCanCreateAccountInOrganizations;
	}


	public void setGuestCanCreateAccountInOrganizations(boolean guestCanCreateAccountInOrganizations) {
		this.guestCanCreateAccountInOrganizations = guestCanCreateAccountInOrganizations;
	}


	public boolean isSharedUsersBetweenOrganizations() {
		return sharedUsersBetweenOrganizations;
	}


	public void setSharedUsersBetweenOrganizations(boolean sharedUsersBetweenOrganizations) {
		this.sharedUsersBetweenOrganizations = sharedUsersBetweenOrganizations;
	}


	public boolean isUseEmailAsUserName() {
		return useEmailAsUserName;
	}


	public void setUseEmailAsUserName(boolean useEmailAsUserName) {
		this.useEmailAsUserName = useEmailAsUserName;
	}


	public boolean isPrivacyPolicyOnSignUp() {
		return privacyPolicyOnSignUp;
	}


	public void setPrivacyPolicyOnSignUp(boolean privacyPolicyOnSignUp) {
		this.privacyPolicyOnSignUp = privacyPolicyOnSignUp;
	}


	public boolean isCaseSensitiveUserName() {
		return caseSensitiveUserName;
	}


	public void setCaseSensitiveUserName(boolean caseSensitiveUserName) {
		this.caseSensitiveUserName = caseSensitiveUserName;
	}


	public boolean isAllowSeveralSessionsPerUser() {
		return allowSeveralSessionsPerUser;
	}


	public void setAllowSeveralSessionsPerUser(boolean allowSeveralSessionsPerUser) {
		this.allowSeveralSessionsPerUser = allowSeveralSessionsPerUser;
	}

	public boolean isForceUpperAndLowerCaseInPassword() {
		return forceUpperAndLowerCaseInPassword;
	}

	public void setForceUpperAndLowerCaseInPassword(boolean forceUpperAndLowerCaseInPassword) {
		this.forceUpperAndLowerCaseInPassword = forceUpperAndLowerCaseInPassword;
	}

	public boolean isForceSpecialCharactersInPassword() {
		return forceSpecialCharactersInPassword;
	}

	public void setForceSpecialCharactersInPassword(boolean forceSpecialCharactersInPassword) {
		this.forceSpecialCharactersInPassword = forceSpecialCharactersInPassword;
	}

	/** @since 8.0 */
	public boolean isAutoGenerateAPI() {
		return autoGenerateAPI;
	}

	/** @since 8.0 */
	public void setAutoGenerateAPI(boolean autoGenerateAPI) {
		this.autoGenerateAPI = autoGenerateAPI;
	}

	/**
	 * Whether the OpenAPI specification and Swagger UI of the REST API are published.
	 * Only takes effect if <code>autoGenerateAPI</code> is true.
	 *
	 * @since 8.1
	 */
	public boolean isPublishOpenAPI() {
		return publishOpenAPI;
	}

	/** @since 8.1 */
	public void setPublishOpenAPI(boolean publishOpenAPI) {
		this.publishOpenAPI = publishOpenAPI;
	}

	/**
	 * Comma-separated list of origins (scheme://host[:port]) allowed to call the
	 * generated REST API from a browser via CORS. Use <code>*</code> to allow any
	 * origin. If empty or null no CORS headers are sent and the API will only be
	 * usable from same-origin pages or non-browser clients.
	 *
	 * @since 8.0
	 */
	public String getApiAllowedOrigins() {
		return apiAllowedOrigins;
	}

	/** @since 8.0 */
	public void setApiAllowedOrigins(String apiAllowedOrigins) {
		this.apiAllowedOrigins = apiAllowedOrigins;
	}

}
