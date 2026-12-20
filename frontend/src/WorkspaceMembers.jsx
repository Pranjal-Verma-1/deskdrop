import React, { useEffect, useState } from "react";
import { Plus } from "lucide-react";
import { Empty, Modal } from "./ui.jsx";

const labels = { OWNER: "Owner", ADMIN: "Admin", MEMBER: "Member" };

export function WorkspaceMembers({
  listMembers, addMember, updateMember, removeMember, user, canManageAdmins,
}) {
  const [members, setMembers] = useState(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [removal, setRemoval] = useState(null);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    let current = true;
    listMembers().then(
      (result) => { if (current) setMembers(result); },
      (failure) => { if (current) setError(failure.message); },
    );
    return () => { current = false; };
  }, [listMembers, reload]);

  async function mutate(operation, message) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await operation();
      setNotice(message);
      setRemoval(null);
      setMembers(null);
      setReload((value) => value + 1);
      return true;
    } catch (failure) {
      setError(failure.message);
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function handleAdd(event) {
    event.preventDefault();
    const form = event.currentTarget;
    const fields = new FormData(form);
    const email = fields.get("email").trim().toLowerCase();
    if (members.some((member) => member.userId?.email?.toLowerCase() === email)) {
      setError("That account is already a workspace member.");
      setNotice("");
      return;
    }
    if (await mutate(() => addMember(email, fields.get("role")), "Member added")) form.reset();
  }

  const unavailable = busy || members === null;
  return (
    <section className="members-panel" aria-label="Workspace member management">
      <form className="members-add" onSubmit={handleAdd}>
        <div>
          <h2>Add a member</h2>
          <p>Enter the email of an existing DeskDrop account.</p>
        </div>
        <fieldset disabled={unavailable}>
          <label>Email<input name="email" type="email" required placeholder="teammate@example.com" /></label>
          <label>Role<select name="role"><option value="MEMBER">Member</option>{canManageAdmins && <option value="ADMIN">Admin</option>}</select></label>
          <button className="primary" type="submit"><Plus size={16} /> Add member</button>
        </fieldset>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {members === null ? (
        error ? <button className="secondary" onClick={() => { setError(""); setReload((value) => value + 1); }}>Retry</button> :
          <p role="status">Loading members…</p>
      ) : (
        <>
          <h2>Workspace members</h2>
          {members.length === 0 ? <Empty title="No workspace members" /> : (
            <ul className="rows members-list">
              {members.map((member) => {
                const account = member.userId;
                const name = account?.name || account?.email || "Account unavailable";
                const ownAccount = account?._id === user._id;
                const editable = !!account && !ownAccount && member.role !== "OWNER" &&
                  (canManageAdmins || member.role === "MEMBER");
                return (
                  <li key={member._id} className="member-row">
                    <span><strong>{name}</strong>{ownAccount && " (you)"}<small>{account?.email}</small></span>
                    {editable && canManageAdmins ? (
                      <select
                        aria-label={"Role for " + name}
                        value={member.role}
                        disabled={unavailable}
                        onChange={(event) => {
                          const role = event.target.value;
                          mutate(() => updateMember(member._id, role), "Role updated");
                        }}
                      >
                        <option value="MEMBER">Member</option>
                        <option value="ADMIN">Admin</option>
                      </select>
                    ) : <span>{labels[member.role] || member.role}</span>}
                    {editable && <button className="secondary" disabled={unavailable} onClick={() => { setError(""); setRemoval({ id: member._id, name }); }}>Remove</button>}
                  </li>
                );
              })}
            </ul>
          )}
        </>
      )}
      {removal && (
        <Modal title="Remove member" onClose={() => { if (!busy) setRemoval(null); }}>
          <div className="detail-body">
            <p>{removal.name} will lose access to this workspace.</p>
            {error && <p className="error" role="alert">{error}</p>}
            <div className="button-row">
              <button className="secondary" disabled={busy} onClick={() => setRemoval(null)}>Cancel</button>
              <button className="primary" disabled={busy} onClick={() => mutate(() => removeMember(removal.id), "Member removed")}>Remove member</button>
            </div>
          </div>
        </Modal>
      )}
    </section>
  );
}
