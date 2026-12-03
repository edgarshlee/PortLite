package com.portlite.shipment;

import com.portlite.identity.CurrentUser;
import com.portlite.identity.Role;

/** 마일스톤을 바꾼 주체. MANUAL일 때만 사용자가 있다. */
record Actor(ChangeSource source, Long userId, Role role) {

	static final Actor SYSTEM = new Actor(ChangeSource.SYSTEM, null, null);

	static Actor manual(CurrentUser user) {
		return new Actor(ChangeSource.MANUAL, user.id(), user.role());
	}

}
