<?php

namespace App\Http\Controllers\V1;

use App\Http\Controllers\Controller;
use App\Models\AuditEvent;
use App\Models\FreeWindow;
use App\Models\Grant;
use App\Models\RoleAssignment;
use App\Models\StoreSubscription;
use App\Models\User;
use App\Services\AccessService;
use Carbon\CarbonImmutable;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

/**
 * On-phone administration (brief section 11). No route here can read diary content: only
 * account, plan, grant and audit tables are touched.
 */
class AdminController extends Controller
{
    public function __construct(private AccessService $access) {}

    public function overview()
    {
        $now = CarbonImmutable::now();
        $freeCutoff = $now->subHours(60 * 24);
        $paidIds = StoreSubscription::whereIn('state', ['active', 'cancelled_paid_through', 'grace'])->pluck('user_id')->unique();
        $grantIds = Grant::whereNull('revoked_at')->where('starts_at', '<=', $now)
            ->where(fn ($q) => $q->whereNull('ends_at')->orWhere('ends_at', '>', $now))->pluck('beneficiary_id')->unique();

        return [
            'registered' => User::count(),
            'free' => FreeWindow::where('first_save_at', '>', $freeCutoff)->count() + User::whereNotIn('id', FreeWindow::pluck('user_id'))->count(),
            'expired' => FreeWindow::where('first_save_at', '<=', $freeCutoff)->whereNotIn('user_id', $paidIds->merge($grantIds))->count(),
            'paid' => $paidIds->count(),
            'complimentary' => $grantIds->count(),
            'failed_subscription_checks' => StoreSubscription::where('next_recheck_at', '<', $now->subHours(24))->count(),
            'grants_expiring_14d' => Grant::whereNull('revoked_at')->whereBetween('ends_at', [$now, $now->addDays(14)])->count(),
            'sync_backlog' => DB::table('jobs')->count(),
            'failed_jobs' => DB::table('failed_jobs')->count(),
        ];
    }

    /** POST so the lookup term stays out of URLs and logs. Exact support ID or verified email only. */
    public function lookup(Request $r)
    {
        $data = $r->validate(['support_id' => 'nullable|string|max:16', 'email' => 'nullable|email']);
        $user = match (true) {
            ! empty($data['support_id']) => User::where('support_id', strtoupper($data['support_id']))->first(),
            ! empty($data['email']) => User::where('email', Str::lower($data['email']))->whereNotNull('email_verified_at')->first(),
            default => null,
        };
        AuditEvent::record('admin.lookup', $r->user()->id, $user?->id, null, ['found' => (bool) $user]);
        if (! $user) {
            return response()->json(['error' => 'not_found'], 404);
        }

        return $this->summary($user);
    }

    private function summary(User $user): array
    {
        $d = $this->access->decide($user);

        return [
            'account_id' => $user->id,
            'support_id' => $user->support_id,
            'masked_email' => $user->maskedEmail(),
            'plan' => $d['source'],
            'store_state' => $d['store_state'],
            'paid_through' => $d['paid_through'],
            'free_until' => $d['free_until'],
            'benefits' => $d['benefits'],
            'grants' => Grant::where('beneficiary_id', $user->id)->orderByDesc('created_at')->get()
                ->map(fn (Grant $g) => $g->only(['id', 'scope', 'starts_at', 'ends_at', 'revoked_at', 'reason'])),
        ];
    }

    public function createGrant(Request $r)
    {
        $data = $r->validate([
            'account_id' => 'required|uuid',
            'scope' => 'nullable|in:full,log,download',
            'ends_at' => 'nullable|date|after:now',
            'reason' => 'required|string|min:3|max:500',
        ]);
        $key = $r->header('Idempotency-Key');
        if (! $key || strlen($key) > 64) {
            return response()->json(['error' => 'idempotency_key_required'], 400);
        }
        if ($existing = Grant::where('idempotency_key', $key)->first()) {
            return response()->json(['grant' => $existing, 'duplicate' => true], 200);
        }
        $user = User::findOrFail($data['account_id']);
        $before = $this->access->decide($user);
        $grant = Grant::create([
            'beneficiary_id' => $user->id, 'scope' => $data['scope'] ?? 'full', 'starts_at' => now(),
            'ends_at' => $data['ends_at'] ?? null, 'issuer_id' => $r->user()->id, 'reason' => $data['reason'],
            'idempotency_key' => $key,
        ]);
        AuditEvent::record('grant.created', $r->user()->id, $user->id, $before['benefits'], $grant->only(['id', 'scope', 'ends_at']), $data['reason']);

        return response()->json([
            'grant' => $grant,
            'recipient' => ['support_id' => $user->support_id, 'masked_email' => $user->maskedEmail()],
            'warning' => $before['source'] === 'subscription' ? 'store_subscription_active_not_cancelled' : null,
            'effective' => 'now',
            'access_after' => $this->access->decide($user)['benefits'],
        ], 201);
    }

    public function updateGrant(Request $r, string $id)
    {
        $data = $r->validate(['ends_at' => 'nullable|date|after:now', 'reason' => 'required|string|min:3|max:500']);
        $grant = Grant::whereNull('revoked_at')->findOrFail($id);
        $old = $grant->only(['ends_at']);
        $grant->update(['ends_at' => $data['ends_at'] ?? null]);
        AuditEvent::record('grant.extended', $r->user()->id, $grant->beneficiary_id, $old, $grant->only(['ends_at']), $data['reason']);

        return $grant;
    }

    public function revokeGrant(Request $r, string $id)
    {
        $reason = $r->validate(['reason' => 'required|string|min:3|max:500'])['reason'];
        $grant = Grant::findOrFail($id);
        if (! $grant->revoked_at) {
            $grant->update(['revoked_at' => now(), 'revoked_by' => $r->user()->id]);
            AuditEvent::record('grant.revoked', $r->user()->id, $grant->beneficiary_id, ['revoked' => false], ['revoked' => true], $reason);
        }

        return ['grant' => $grant->fresh(), 'access_after' => $this->access->decide(User::findOrFail($grant->beneficiary_id))['benefits']];
    }

    public function grants(Request $r)
    {
        $q = Grant::query()->orderByDesc('created_at');
        if ($r->query('status') === 'active') {
            $q->whereNull('revoked_at')->where(fn ($w) => $w->whereNull('ends_at')->orWhere('ends_at', '>', now()));
        }

        return $q->limit(200)->get(['id', 'beneficiary_id', 'scope', 'starts_at', 'ends_at', 'revoked_at', 'reason']);
    }

    /** Owner only. Managers may be appointed or removed; ownership is never conferred through the API. */
    public function roles()
    {
        return RoleAssignment::whereNull('revoked_at')->get()->map(fn ($a) => [
            'id' => $a->id, 'role' => $a->role, 'support_id' => User::find($a->user_id)?->support_id,
        ]);
    }

    public function appointManager(Request $r)
    {
        $data = $r->validate(['account_id' => 'required|uuid', 'reason' => 'required|string|min:3|max:500']);
        $user = User::findOrFail($data['account_id']);
        if ($user->hasRole('manager', 'owner')) {
            return response()->json(['error' => 'already_has_role'], 409);
        }
        $a = RoleAssignment::create(['user_id' => $user->id, 'role' => 'manager', 'assigned_by' => $r->user()->id]);
        AuditEvent::record('role.appointed', $r->user()->id, $user->id, null, ['role' => 'manager'], $data['reason']);

        return response()->json($a, 201);
    }

    public function removeRole(Request $r, int $id)
    {
        $reason = $r->validate(['reason' => 'required|string|min:3|max:500'])['reason'];
        $a = RoleAssignment::whereNull('revoked_at')->findOrFail($id);
        if ($a->role === 'owner' && RoleAssignment::whereNull('revoked_at')->where('role', 'owner')->count() <= 1) {
            return response()->json(['error' => 'final_owner'], 409);
        }
        $a->update(['revoked_at' => now()]);
        AuditEvent::record('role.removed', $r->user()->id, $a->user_id, ['role' => $a->role], null, $reason);

        return response()->noContent();
    }

    public function audit()
    {
        return AuditEvent::orderByDesc('id')->limit(200)->get();
    }
}
