<?php

namespace App\Http\Controllers\V1;

use App\Http\Controllers\Controller;
use App\Models\AuditEvent;
use App\Models\Device;
use App\Services\TokenService;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Cache;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Str;

class AccountController extends Controller
{
    public function __construct(private TokenService $tokens) {}

    public function me(Request $r)
    {
        $u = $r->user();

        return [
            'account_id' => $u->id,
            'support_id' => $u->support_id,
            'email' => $u->email,
            'email_verified' => (bool) $u->email_verified_at,
            'methods' => $u->identities()->pluck('provider')->unique()->values(),
            'mfa_enrolled' => (bool) $u->mfa_secret,
            'roles' => $u->roles()->pluck('role'),
        ];
    }

    public function devices(Request $r)
    {
        $current = Str::after($r->user()->currentAccessToken()->name, 'device:');

        return Device::where('user_id', $r->user()->id)->whereNull('revoked_at')->get()
            ->map(fn ($d) => ['id' => $d->id, 'platform' => $d->platform, 'label' => $d->label, 'last_sync_at' => $d->last_sync_at, 'current' => $d->id === $current]);
    }

    public function revokeDevice(Request $r, string $id)
    {
        $this->tokens->revokeDevice(Device::where('user_id', $r->user()->id)->findOrFail($id));

        return response()->noContent();
    }

    /**
     * Delete the account. Needs a sign-in less than 10 minutes old and an Idempotency-Key.
     * Revokes access at once, removes identities and diary records, and returns a receipt.
     */
    public function destroy(Request $r)
    {
        $key = $r->header('Idempotency-Key');
        if (! $key || strlen($key) > 64) {
            return response()->json(['error' => 'idempotency_key_required'], 400);
        }
        $existing = DB::table('deletion_receipts')->where('idempotency_key', $key)->first();
        if ($existing) {
            return response()->json(['receipt_id' => $existing->id, 'status' => $existing->status], 202);
        }
        $token = $r->user()->currentAccessToken();
        if ($token->created_at->lt(now()->subMinutes(10)) && ! Cache::get('stepup:'.$token->id)) {
            return response()->json(['error' => 'recent_sign_in_required'], 401);
        }
        $user = $r->user();
        $receipt = (string) Str::uuid();
        DB::transaction(function () use ($user, $key, $receipt) {
            DB::table('deletion_receipts')->insert([
                'id' => $receipt, 'user_hash' => hash('sha256', $user->id), 'status' => 'completed', 'idempotency_key' => $key,
                'requested_at' => now(), 'completed_at' => now(), 'created_at' => now(), 'updated_at' => now(),
            ]);
            $this->tokens->revokeAll($user);
            AuditEvent::record('account.deleted', null, $user->id, null, null);
            // Foreign keys cascade to identities, devices, tokens, records, receipts, grants and windows.
            $user->delete();
        });

        return response()->json(['receipt_id' => $receipt, 'status' => 'completed'], 202);
    }

    public function deletionStatus(string $id)
    {
        $row = DB::table('deletion_receipts')->where('id', $id)->first();

        return $row ? ['receipt_id' => $row->id, 'status' => $row->status, 'completed_at' => $row->completed_at]
            : response()->json(['error' => 'not_found'], 404);
    }
}
