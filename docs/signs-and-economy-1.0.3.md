# Signs and economy compatibility in 1.0.3

Build: `assemble --offline`, no tests run as requested. Compilation succeeded; in-game
verification is still needed, particularly for the new rendering and synchronization mixins.

## Create Deco and Nifty

Old Create Deco decals have the opposite facing convention to wall placards. Migration
now reverses north/south and east/west and sets face=wall, including when the original
pack is loaded from an existing config copy. Only legacy decal inputs are transformed;
existing modern placards are not flipped repeatedly. Reimport from the original to fix
placards migrated by earlier versions.

All `nifty:*_sign` states now receive alt=false, including already saved alt=true states.
Other properties are retained. This is a persistent override while migration is enabled:
intentional alternate variants also reset on chunk reload. Existing post repairs remain.

## Long hanging-sign text

Install BlockMigrator on clients as well as the server. The client renderer displays the
complete four modern text rows and scales oversized rows uniformly to the available width
instead of taking only the first wrapped segment. Formatting, text colour and glow remain.
The earlier seven-to-four-line reflow remains; very long text becomes small. This also
works for previously migrated signs whose full text still exists in their saved messages.
No extra signs or surrounding block edits are made.

## Rent acceptors

The installed CalemiCrime port's BlockEntityContainerBase bridges legacy load/save methods,
but lacks the custom update tag and update packet implemented by its non-container base.
The added BlockEntity mixin supplies both only for calemicrime:rent_acceptor, synchronizing
the complete saved fields to clients. This addresses the likely path where an options
screen starts with constructor defaults and writes them back. It does not rewrite rent
prices, tenants, timing or plot definitions.

Evidence: at -807,79,434, `world copy this` contains FileKey=Warehouse_Slanted,
CostToFillRentTime=21900 and MaxRentTime=120. The upgraded world and /data log show an
empty key and default cost/duration=1. At 138,80,174, the disk initially retained
ChinaTown_Apartment and its settings, while the user subsequently observed empty data
in-game. Exact runtime confirmation of the synchronization cause remains outstanding.
Start from an original copy for fields already overwritten; this fix cannot infer them.

## Trading posts

The new optional pack maps calemieconomy:trading_post to ceconomynextgen:trading_post.
After palette conversion, entity conversion carries over trade amount, buy/admin mode,
broadcast delay, and converts:

* StackForSale to TradeStack using Minecraft's item-stack datafix from 1.18.2.
* Items into the new 27-slot Inventory compound, preserving slot indices.
* The old price into TradePrice: saved current price for dynamic trades; starting price
  with the administrator modifier where applicable for fixed trades.
* Security.OwnerName into OwnerName and an existing OwnerID UUID where present.

Dynamic pricing becomes a fixed saved price, with a warning. Owner names do not establish
UUID ownership in the new mod; posts lacking UUIDs warn and require ownership review.
Missing sale items (for example CGM ammunition) still need item replacements/their mod;
the datafix does not invent substitutes. Old FileKey-based configuration integration is
not present in the new trading-post implementation. Test transactions before opening shops.

No world files were edited during development.
