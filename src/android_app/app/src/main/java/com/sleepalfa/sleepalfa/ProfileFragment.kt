package com.sleepalfa.sleepalfa

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase

/**
 * Profile screen — shows user info and account actions.
 */
class ProfileFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_profile, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val user = Firebase.auth.currentUser

        val txtName = view.findViewById<TextView>(R.id.txt_profile_name)
        val txtEmail = view.findViewById<TextView>(R.id.txt_profile_email)

        txtName.text = user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.substringBefore('@')
            ?: "User"
        txtEmail.text = user?.email ?: ""

        view.findViewById<View>(R.id.card_health_data).setOnClickListener {
            findNavController().navigate(R.id.action_profile_to_health_data)
        }

        view.findViewById<View>(R.id.btn_logout).setOnClickListener {
            Firebase.auth.signOut()
            startActivity(Intent(requireContext(), LoginActivity::class.java))
            requireActivity().finish()
        }
    }
}
