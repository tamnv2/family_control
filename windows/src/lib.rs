//! Pure controller rules; no network, UI or data collection.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DevicePolicy {
    pub retention_days: u16,
    pub sync_minutes: u16,
    pub unlock_on_disconnect: bool,
    pub offline_schedule: bool,
    pub disconnect_seconds: u16,
}

impl Default for DevicePolicy {
    fn default() -> Self {
        Self {
            retention_days: 30,
            sync_minutes: 15,
            unlock_on_disconnect: false,
            offline_schedule: false,
            disconnect_seconds: 60,
        }
    }
}

impl DevicePolicy {
    pub fn valid(self) -> bool {
        (1..=365).contains(&self.retention_days)
            && matches!(self.sync_minutes, 0 | 15 | 30 | 60 | 120)
            && matches!(self.disconnect_seconds, 15 | 30 | 60 | 120 | 300)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Connection {
    Offline,
    Untrusted,
    Authenticated,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum DataQuality {
    Available,
    Partial,
    Unavailable,
    PermissionRequired,
}

/// Missing metrics must not be rendered as zero.
pub fn valid_metric(quality: DataQuality, value: Option<u64>) -> bool {
    match quality {
        DataQuality::Available | DataQuality::Partial => value.is_some(),
        DataQuality::Unavailable | DataQuality::PermissionRequired => value.is_none(),
    }
}

pub fn can_send_restriction(
    connection: Connection,
    service_enabled: bool,
    overlay_granted: bool,
    seconds: u32,
) -> bool {
    connection == Connection::Authenticated
        && service_enabled
        && overlay_granted
        && (1..=7200).contains(&seconds)
}

/// Controller must not claim success before an authenticated, matching ACK.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ResultState {
    Pending,
    Applied,
    Rejected,
    Unconfirmed,
}

pub fn acknowledge(
    request_matches: bool,
    authenticated: bool,
    applied: bool,
    revision: u64,
    last_revision: u64,
) -> Option<ResultState> {
    if !request_matches || !authenticated || revision < last_revision {
        return None;
    }
    Some(if applied {
        ResultState::Applied
    } else {
        ResultState::Rejected
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn revision_two_defaults() {
        let policy = DevicePolicy::default();
        assert_eq!((policy.retention_days, policy.sync_minutes), (30, 15));
        assert!(policy.valid());
        assert!(!DevicePolicy { retention_days: 0, ..policy }.valid());
        assert!(!DevicePolicy { sync_minutes: 1, ..policy }.valid());
    }

    #[test]
    fn restriction_is_finite_and_authorized() {
        assert!(can_send_restriction(Connection::Authenticated, true, true, 1800));
        for connection in [Connection::Offline, Connection::Untrusted] {
            assert!(!can_send_restriction(connection, true, true, 1800));
        }
        assert!(!can_send_restriction(Connection::Authenticated, false, true, 1800));
        assert!(!can_send_restriction(Connection::Authenticated, true, false, 1800));
        assert!(!can_send_restriction(Connection::Authenticated, true, true, 0));
        assert!(!can_send_restriction(Connection::Authenticated, true, true, 7201));
    }

    #[test]
    fn unknown_is_not_zero() {
        assert!(valid_metric(DataQuality::Available, Some(0)));
        assert!(valid_metric(DataQuality::Unavailable, None));
        assert!(!valid_metric(DataQuality::PermissionRequired, Some(0)));
    }

    #[test]
    fn stale_or_untrusted_ack_is_ignored() {
        assert_eq!(acknowledge(true, true, true, 9, 10), None);
        assert_eq!(acknowledge(true, false, true, 10, 10), None);
        assert_eq!(acknowledge(false, true, true, 10, 10), None);
        assert_eq!(acknowledge(true, true, true, 10, 10), Some(ResultState::Applied));
    }
}
