-- Billing V2: household identity, credentials and deny-by-default resource ownership.
CREATE TABLE household (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    created_at TEXT NOT NULL
);

CREATE TABLE user_identity (
    id INTEGER PRIMARY KEY,
    household_id INTEGER NOT NULL REFERENCES household(id),
    member_id INTEGER NOT NULL UNIQUE REFERENCES member(id),
    role TEXT NOT NULL CHECK (role IN ('ADMIN','MEMBER','GUEST')),
    status TEXT NOT NULL CHECK (status IN ('PENDING','ACTIVE','INACTIVE')),
    requires_setup INTEGER NOT NULL DEFAULT 1 CHECK (requires_setup IN (0,1)),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE TABLE credential (
    identity_id INTEGER PRIMARY KEY REFERENCES user_identity(id),
    kind TEXT NOT NULL CHECK (kind IN ('PIN','PASSWORD')),
    algorithm TEXT NOT NULL CHECK (algorithm = 'PBKDF2WithHmacSHA256'),
    iterations INTEGER NOT NULL CHECK (iterations >= 100000),
    salt BLOB NOT NULL CHECK (length(salt) >= 16),
    password_hash BLOB NOT NULL CHECK (length(password_hash) >= 32),
    failed_attempts INTEGER NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
    locked_until TEXT,
    updated_at TEXT NOT NULL
);

CREATE TABLE auth_session (
    id TEXT PRIMARY KEY CHECK (length(id) >= 32),
    identity_id INTEGER NOT NULL REFERENCES user_identity(id),
    created_at TEXT NOT NULL,
    last_verified_at TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    revoked_at TEXT
);

CREATE TABLE resource_access (
    resource_type TEXT NOT NULL CHECK (resource_type IN ('ACCOUNT','TXN','BUDGET','RECURRING_RULE','SAVINGS_GOAL')),
    resource_id INTEGER NOT NULL,
    household_id INTEGER NOT NULL REFERENCES household(id),
    owner_member_id INTEGER NOT NULL REFERENCES member(id),
    visibility TEXT NOT NULL CHECK (visibility IN ('FAMILY','PERSONAL_SHARED','PRIVATE')),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    PRIMARY KEY (resource_type, resource_id)
);

CREATE TABLE privacy_grant (
    id INTEGER PRIMARY KEY,
    owner_member_id INTEGER NOT NULL REFERENCES member(id),
    grantee_identity_id INTEGER NOT NULL REFERENCES user_identity(id),
    resource_type TEXT CHECK (resource_type IS NULL OR resource_type IN ('ACCOUNT','TXN','BUDGET','RECURRING_RULE','SAVINGS_GOAL')),
    resource_id INTEGER,
    granted_at TEXT NOT NULL,
    expires_at TEXT,
    revoked_at TEXT,
    CHECK ((resource_type IS NULL AND resource_id IS NULL) OR (resource_type IS NOT NULL AND resource_id IS NOT NULL))
);

CREATE TABLE savings_goal (
    id INTEGER PRIMARY KEY,
    household_id INTEGER NOT NULL REFERENCES household(id),
    owner_member_id INTEGER NOT NULL REFERENCES member(id),
    name TEXT NOT NULL CHECK (length(name) BETWEEN 1 AND 60),
    target_minor INTEGER NOT NULL CHECK (target_minor > 0),
    saved_minor INTEGER NOT NULL DEFAULT 0 CHECK (saved_minor >= 0),
    target_date TEXT,
    visibility TEXT NOT NULL CHECK (visibility IN ('FAMILY','PERSONAL_SHARED','PRIVATE')),
    status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','COMPLETED','INACTIVE')),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE INDEX ix_identity_household_status ON user_identity(household_id, status, role);
CREATE INDEX ix_session_identity_expiry ON auth_session(identity_id, expires_at, revoked_at);
CREATE INDEX ix_access_owner_visibility ON resource_access(owner_member_id, visibility, resource_type);
CREATE INDEX ix_grant_grantee_active ON privacy_grant(grantee_identity_id, revoked_at, expires_at);
CREATE INDEX ix_goal_owner_status ON savings_goal(owner_member_id, status);

INSERT INTO household(id, name, created_at)
SELECT 1, '我的家庭', strftime('%Y-%m-%d %H:%M:%S', 'now', 'localtime');

INSERT INTO user_identity(household_id, member_id, role, status, requires_setup, created_at, updated_at)
SELECT 1, id,
       CASE WHEN is_default = 1 THEN 'ADMIN' ELSE 'MEMBER' END,
       CASE WHEN is_default = 1 THEN 'PENDING' ELSE 'INACTIVE' END,
       1, created_at, updated_at
FROM member;

INSERT INTO resource_access(resource_type, resource_id, household_id, owner_member_id, visibility, created_at, updated_at)
SELECT 'ACCOUNT', a.id, 1, m.id, 'PRIVATE', a.created_at, a.updated_at
FROM account a JOIN member m ON m.is_default = 1;

INSERT INTO resource_access(resource_type, resource_id, household_id, owner_member_id, visibility, created_at, updated_at)
SELECT 'TXN', t.id, 1, COALESCE(t.member_id, m.id), 'PRIVATE', t.created_at, t.updated_at
FROM txn t JOIN member m ON m.is_default = 1;

INSERT INTO resource_access(resource_type, resource_id, household_id, owner_member_id, visibility, created_at, updated_at)
SELECT 'BUDGET', b.id, 1, m.id, 'PRIVATE', b.created_at, b.updated_at
FROM budget b JOIN member m ON m.is_default = 1;

INSERT INTO resource_access(resource_type, resource_id, household_id, owner_member_id, visibility, created_at, updated_at)
SELECT 'RECURRING_RULE', r.id, 1, m.id, 'PRIVATE', r.created_at, r.updated_at
FROM recurring_rule r JOIN member m ON m.is_default = 1;
