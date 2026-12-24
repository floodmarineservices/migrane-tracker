<?php

namespace App\Http\Controllers\V1;

use App\Http\Controllers\Controller;
use App\Models\AuditEvent;
use App\Models\StoreSubscription;
use App\Services\AccessService;
use App\Services\StoreVerifier;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Crypt;

class AccessController extends Controller
{
    public function __construct(private AccessService $access) {}

    public function show(Request $r)
    {
        return $this->access->decide($r->user());
    }

    public function publicKey()
    {
        return ['alg' => 'Ed25519', 'public_key' => $this->access->publicKey()];
    }

    /** Store proof only. The client can never send a price or a "paid" flag. */
    public function verify(Request $r, StoreVerifier $verifier)
    {
        $data = $r->validate(['store' => 'required|in:apple,google', 'proof' => 'required|string|max:20000']);
        try {
            $v = $verifier->verify($data['store'], $data['proof']);
        } catch (\RuntimeException $e) {
            return response()->json(['error' => $e->getMessage() === 'store_verification_not_configured' ? 'store_not_configured' : 'proof_invalid'], $e->getMessage() === 'store_verification_not_configured' ? 503 : 422);
        }
        if ($v['environment'] !== config('migrane.store_environment')) {
            return response()->json(['error' => 'wrong_environment'], 422);
        }
        if ($v['product_id'] !== config('migrane.products.'.$v['store'])) {
            return response()->json(['error' => 'unknown_product'], 422);
        }
        // Bind to the opaque account token. Proof bound to another account never transfers.
        if ($v['app_account_token'] !== null && $v['app_account_token'] !== $r->user()->id) {
            return response()->json(['error' => 'bound_to_other_account'], 409);
        }
        $hash = hash('sha256', $v['store'].'|'.$v['original_transaction_id']);
        $sub = StoreSubscription::where('original_transaction_hash', $hash)->first();
        if ($sub && $sub->user_id !== $r->user()->id) {
            return response()->json(['error' => 'bound_to_other_account'], 409);
        }
        $old = $sub?->only(['state', 'paid_through']);
        $sub = StoreSubscription::updateOrCreate(['original_transaction_hash' => $hash], [
            'user_id' => $r->user()->id, 'store' => $v['store'], 'environment' => $v['environment'],
            'product_id' => $v['product_id'], 'purchase_token' => Crypt::encryptString($data['proof']),
            'state' => $v['state'], 'paid_through' => $v['paid_through'], 'next_recheck_at' => now()->addHours(6),
        ]);
        AuditEvent::record('subscription.verified', $r->user()->id, $r->user()->id, $old, $sub->only(['state', 'paid_through']));

        return $this->access->decide($r->user());
    }
}
