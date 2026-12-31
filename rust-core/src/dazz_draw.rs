//! Local Dazz Draw selection. The host supplies its curated, authorized index
//! and a live, authenticated peer context. No incoming offer can grant access.
//! IDs are opaque handles scoped to that index, never media or account data.

use std::collections::HashSet;
use std::num::NonZeroU64;

#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
pub enum Origin {
    Local,
    Online,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Scope {
    Only(Origin),
    Mixed,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
pub enum Kind {
    Song,
    Album,
    Playlist,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
pub struct Reference {
    pub id: NonZeroU64,
    pub origin: Origin,
    pub kind: Kind,
}

/// An explicit sharing grant for one peer in one active session.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Grant {
    pub peer: NonZeroU64,
    pub session: NonZeroU64,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Audience {
    Personal,
    Peer { grant: Grant, opted_in: bool },
}

#[derive(Clone, Copy, Debug)]
pub struct Entry {
    pub reference: Reference,
    pub authorized: bool,
    pub curated: bool,
    pub shared_with: Option<Grant>,
}

impl Entry {
    fn permits(&self, audience: Audience) -> bool {
        self.authorized
            && self.curated
            && match audience {
                Audience::Personal => true,
                Audience::Peer { grant, opted_in } => opted_in && self.shared_with == Some(grant),
            }
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum DrawError {
    ConsentRequired,
    AmbiguousCatalog,
    NoSelection,
    AccessChanged,
}

/// Inject a zero-based position in the eligible sequence. Out-of-range
/// choices never fall back to entries outside the selected scope.
pub fn draw(
    catalog: &[Entry],
    scope: Scope,
    audience: Audience,
    index: usize,
) -> Result<HiddenPick, DrawError> {
    if matches!(
        audience,
        Audience::Peer {
            opted_in: false,
            ..
        }
    ) {
        return Err(DrawError::ConsentRequired);
    }
    let mut seen = HashSet::new();
    let mut eligible = 0;
    let mut selected = None;
    for entry in catalog {
        if matches!(scope, Scope::Only(source) if entry.reference.origin != source) {
            continue;
        }
        // Duplicate grants must not weight a pick or override a denial.
        if !seen.insert(entry.reference) {
            return Err(DrawError::AmbiguousCatalog);
        }
        if entry.permits(audience) {
            if eligible == index {
                selected = Some(entry.reference);
            }
            eligible += 1;
        }
    }
    Ok(HiddenPick {
        reference: selected.ok_or(DrawError::NoSelection)?,
        audience,
    })
}

/// Intentionally neither printable nor clonable. Dropping cancels the pick.
#[must_use]
pub struct HiddenPick {
    reference: Reference,
    audience: Audience,
}

impl HiddenPick {
    fn check(&self, catalog: &[Entry], audience: Audience) -> Result<(), DrawError> {
        let mut matching = catalog.iter().filter(|e| e.reference == self.reference);
        if audience != self.audience
            || !matching.next().is_some_and(|e| e.permits(audience))
            || matching.next().is_some()
        {
            return Err(DrawError::AccessChanged);
        }
        Ok(())
    }

    pub fn reveal(self, catalog: &[Entry], audience: Audience) -> Result<Preview, DrawError> {
        self.check(catalog, audience)?;
        Ok(Preview(self))
    }
}

/// Resolve display metadata locally for the preview. Only explicit acceptance
/// yields an Accepted value. The caller still owns the import decision.
#[must_use]
pub struct Preview(HiddenPick);

impl Preview {
    pub fn reference(&self) -> Reference {
        self.0.reference
    }

    pub fn cancel(self) {}

    pub fn accept(self, catalog: &[Entry], audience: Audience) -> Result<Accepted, DrawError> {
        self.0.check(catalog, audience)?;
        Ok(Accepted(self.0.reference))
    }
}

#[must_use]
pub struct Accepted(Reference);

impl Accepted {
    pub fn into_reference(self) -> Reference {
        self.0
    }
}

fn local_song(handle: u32) -> Option<Entry> {
    Some(Entry {
        reference: Reference {
            id: NonZeroU64::new(handle.into())?,
            origin: Origin::Local,
            kind: Kind::Song,
        },
        authorized: true,
        curated: true,
        shared_with: None,
    })
}

/// Only the trusted Library adapter supplies opaque handles. This interface
/// cannot opt into a peer session or introduce a remote source.
pub(crate) fn reveal_local_song(eligible: Vec<u32>, position: u32) -> Option<Preview> {
    let catalog = eligible
        .into_iter()
        .map(local_song)
        .collect::<Option<Vec<_>>>()?;
    draw(
        &catalog,
        Scope::Only(Origin::Local),
        Audience::Personal,
        position as usize,
    )
    .ok()?
    .reveal(&catalog, Audience::Personal)
    .ok()
}

pub(crate) fn accept_local_song(preview: Preview, live_handle: u32) -> Option<u32> {
    let accepted = preview
        .accept(&[local_song(live_handle)?], Audience::Personal)
        .ok()?;
    u32::try_from(accepted.into_reference().id.get()).ok()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn grant() -> Grant {
        Grant {
            peer: NonZeroU64::new(4).unwrap(),
            session: NonZeroU64::new(9).unwrap(),
        }
    }

    fn peer() -> Audience {
        Audience::Peer {
            grant: grant(),
            opted_in: true,
        }
    }

    fn entry(origin: Origin, kind: Kind) -> Entry {
        Entry {
            reference: Reference {
                id: NonZeroU64::MIN,
                origin,
                kind,
            },
            authorized: true,
            curated: true,
            shared_with: Some(grant()),
        }
    }

    #[test]
    fn scope_and_index_apply_only_to_eligible_entries() {
        let local = entry(Origin::Local, Kind::Song);
        let online = entry(Origin::Online, Kind::Album);
        let mut blocked = entry(Origin::Online, Kind::Playlist);
        blocked.authorized = false;
        let mut excluded = entry(Origin::Local, Kind::Playlist);
        excluded.curated = false;
        let catalog = [blocked, local, excluded, online];
        for (scope, index, expected) in [
            (Scope::Only(Origin::Local), 0, local),
            (Scope::Only(Origin::Online), 0, online),
            (Scope::Mixed, 1, online),
        ] {
            let preview = draw(&catalog, scope, Audience::Personal, index)
                .unwrap()
                .reveal(&catalog, Audience::Personal)
                .unwrap();
            assert_eq!(preview.reference(), expected.reference);
            preview.cancel();
        }
        for index in [2, usize::MAX] {
            assert!(matches!(
                draw(&catalog, Scope::Mixed, Audience::Personal, index),
                Err(DrawError::NoSelection)
            ));
        }
    }

    #[test]
    fn surprise_requires_both_parties_and_matching_session() {
        let shared = entry(Origin::Local, Kind::Playlist);
        let private = Entry {
            shared_with: None,
            ..shared
        };
        assert!(draw(&[private], Scope::Mixed, peer(), 0).is_err());
        let off = Audience::Peer {
            grant: grant(),
            opted_in: false,
        };
        assert!(matches!(
            draw(&[shared], Scope::Mixed, off, 0),
            Err(DrawError::ConsentRequired)
        ));
        for wrong in [
            Grant {
                peer: NonZeroU64::MIN,
                ..grant()
            },
            Grant {
                session: NonZeroU64::MIN,
                ..grant()
            },
        ] {
            let other = Audience::Peer {
                grant: wrong,
                opted_in: true,
            };
            assert!(draw(&[shared], Scope::Mixed, other, 0).is_err());
        }
        let pick = draw(&[shared], Scope::Mixed, peer(), 0).unwrap();
        assert!(pick.reveal(&[private], peer()).is_err());
        let preview = || {
            draw(&[shared], Scope::Mixed, peer(), 0)
                .unwrap()
                .reveal(&[shared], peer())
                .unwrap()
        };
        assert!(preview().accept(&[private], peer()).is_err());
        assert!(preview().accept(&[shared], off).is_err());
        assert!(preview().accept(&[shared], Audience::Personal).is_err());
        assert!(preview().accept(&[], peer()).is_err());
        assert_eq!(
            preview()
                .accept(&[shared], peer())
                .unwrap()
                .into_reference(),
            shared.reference
        );
    }

    #[test]
    fn duplicate_or_revoked_references_fail_closed() {
        let item = entry(Origin::Online, Kind::Song);
        let revoked = Entry {
            authorized: false,
            ..item
        };
        assert!(matches!(
            draw(&[item, revoked], Scope::Mixed, peer(), 0),
            Err(DrawError::AmbiguousCatalog)
        ));
        let preview = || {
            draw(&[item], Scope::Mixed, peer(), 0)
                .unwrap()
                .reveal(&[item], peer())
                .unwrap()
        };
        assert!(preview().accept(&[item, item], peer()).is_err());
        assert!(preview().accept(&[revoked], peer()).is_err());
    }
}
