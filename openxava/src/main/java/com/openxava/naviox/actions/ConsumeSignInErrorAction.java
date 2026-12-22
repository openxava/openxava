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

package com.openxava.naviox.actions;

import org.openxava.actions.*;
import org.openxava.util.*;

/**
 * Shows the SSO sign in error stored in the session and removes it. <p>
 * 
 * SSO implementations (OIDC, SAML, etc.) cannot add errors to the SignIn
 * view directly because they run outside the module lifecycle, so they store
 * the error key in the {@code naviox.signInError} session attribute. This
 * action runs on each SignIn request, moves the error to the view and
 * consumes the attribute.
 * 
 * @since 8.1
 * @author Javier Paniza
 */
public class ConsumeSignInErrorAction extends ViewBaseAction {

	public void execute() throws Exception {
		String signInError = (String) getRequest().getSession().getAttribute("naviox.signInError");
		if (!Is.emptyString(signInError)) {
			getRequest().getSession().removeAttribute("naviox.signInError");
			addError(signInError);
		}
	}

}
