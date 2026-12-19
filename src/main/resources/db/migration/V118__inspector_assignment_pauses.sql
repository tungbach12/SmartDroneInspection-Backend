CREATE TABLE inspector_assignment_pauses (
    inspector_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE
);
