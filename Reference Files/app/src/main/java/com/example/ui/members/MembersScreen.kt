package com.example.ui.members

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MemberEntity
import com.example.ui.components.EmptyStateView
import com.example.ui.contributions.ContributionsScreenContent
import com.example.ui.theme.AmanahThemeColors
import com.example.ui.viewmodel.AmanahViewModel
import com.example.util.CurrencyFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembersScreen(
    viewModel: AmanahViewModel,
    modifier: Modifier = Modifier,
    initialTab: Int = 0 // 0: Member Directory, 1: Monthly Register
) {
    val context = LocalContext.current
    val allMembers by viewModel.allMembers.collectAsState()
    val currentRate by viewModel.currentRate.collectAsState()
    var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab) }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filterStatus by rememberSaveable { mutableIntStateOf(0) } // 0: All, 1: Active, 2: Inactive

    var selectedMemberIdForDetail by rememberSaveable { mutableStateOf<Long?>(null) }
    var memberIdToEdit by rememberSaveable { mutableStateOf<Long?>(null) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var showChangeRateDialog by rememberSaveable { mutableStateOf(false) }
    val selectedMonth by viewModel.selectedMonth.collectAsState()

    val selectedMemberForDetail = remember(selectedMemberIdForDetail, allMembers) {
        selectedMemberIdForDetail?.let { id -> allMembers.find { it.id == id } }
    }
    val memberToEdit = remember(memberIdToEdit, allMembers) {
        memberIdToEdit?.let { id -> allMembers.find { it.id == id } }
    }

    val activeCount = remember(allMembers) { allMembers.count { it.isActive } }
    val inactiveCount = remember(allMembers) { allMembers.size - activeCount }
    val filteredMembers = remember(allMembers, searchQuery, filterStatus) {
        allMembers.filter { member ->
            val matchesSearch = searchQuery.isBlank() ||
                member.fullName.contains(searchQuery, ignoreCase = true) ||
                member.phoneNumber.contains(searchQuery, ignoreCase = true) ||
                (member.cnic?.contains(searchQuery, ignoreCase = true) == true)
            val matchesStatus = when (filterStatus) {
                1 -> member.isActive
                2 -> !member.isActive
                else -> true
            }
            matchesSearch && matchesStatus
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Member Register",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(
                        onClick = { showChangeRateDialog = true },
                        modifier = Modifier.size(48.dp).testTag("members_change_rate_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Change Monthly Amount",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_member_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Member")
                }
            }
        },
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
        ) {
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Members (${allMembers.size})", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Monthly Register", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }

            if (selectedTab == 0) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search by name, phone or CNIC...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("member_search_input"),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item(key = "all") {
                            FilterChip(
                                selected = filterStatus == 0,
                                onClick = { filterStatus = 0 },
                                label = { Text("All (${allMembers.size})") }
                            )
                        }
                        item(key = "active") {
                            FilterChip(
                                selected = filterStatus == 1,
                                onClick = { filterStatus = 1 },
                                label = { Text("Active ($activeCount)") }
                            )
                        }
                        item(key = "inactive") {
                            FilterChip(
                                selected = filterStatus == 2,
                                onClick = { filterStatus = 2 },
                                label = { Text("Inactive ($inactiveCount)") }
                            )
                        }
                    }
                }

                if (filteredMembers.isEmpty()) {
                    EmptyStateView(
                        icon = Icons.Default.People,
                        title = if (allMembers.isEmpty()) "No Members Yet" else "No Matching Members",
                        subtitle = if (allMembers.isEmpty()) "Tap the '+' button below to register your first committee member."
                        else "Try a different name, phone number, or status filter."
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredMembers, key = { it.id }) { member ->
                            MemberCardItem(
                                member = member,
                                currentRate = currentRate,
                                onClick = { selectedMemberIdForDetail = member.id },
                                onShareStatement = { viewModel.shareMemberStatement(context, member.id) }
                            )
                        }
                    }
                }
            } else {
                ContributionsScreenContent(viewModel = viewModel)
            }
        }
        }
    }

    if (showAddDialog) {
        AddEditMemberDialog(
            initialMember = null,
            viewModel = viewModel,
            onDismiss = { showAddDialog = false },
            onSave = { name, phone, cnic, contribution, joiningDate, dueFromMonth, scanPath, remarks ->
                viewModel.addMember(
                    name = name,
                    phone = phone,
                    cnic = cnic,
                    monthlyContribution = contribution,
                    joiningDate = joiningDate,
                    dueFromMonth = dueFromMonth,
                    documentScanUri = scanPath,
                    remarks = remarks
                )
                showAddDialog = false
            }
        )
    }

    memberToEdit?.let { member ->
        AddEditMemberDialog(
            initialMember = member,
            viewModel = viewModel,
            onDismiss = { memberIdToEdit = null },
            onSave = { name, phone, cnic, contribution, joiningDate, dueFromMonth, scanPath, remarks ->
                viewModel.updateMember(
                    member.copy(
                        fullName = name,
                        phoneNumber = phone,
                        cnic = cnic,
                        monthlyContribution = contribution,
                        joiningDate = joiningDate,
                        dueFromMonth = dueFromMonth,
                        documentScanUri = scanPath ?: member.documentScanUri,
                        remarks = remarks
                    )
                )
                memberIdToEdit = null
            }
        )
    }

    selectedMemberForDetail?.let { member ->
        MemberDetailDialog(
            member = member,
            viewModel = viewModel,
            onDismiss = { selectedMemberIdForDetail = null },
            onEdit = {
                memberIdToEdit = member.id
                selectedMemberIdForDetail = null
            }
        )
    }

    if (showChangeRateDialog) {
        ChangeRateDialog(
            currentMonth = selectedMonth,
            viewModel = viewModel,
            onDismiss = { showChangeRateDialog = false },
            onSuccess = { showChangeRateDialog = false }
        )
    }
}

@Composable
fun MemberCardItem(
    member: MemberEntity,
    currentRate: Long,
    onClick: () -> Unit,
    onShareStatement: () -> Unit
) {
    val extendedColors = AmanahThemeColors.current
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("member_card_${member.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = member.fullName.take(1).uppercase(),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = member.fullName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (member.documentScanUri != null) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = "Document Attached",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Text(
                    text = member.phoneNumber,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "Contribution: ${CurrencyFormatter.formatPkr(currentRate)}/mo",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (member.isActive) extendedColors.paid.copy(alpha = 0.12f) else extendedColors.unpaid.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = if (member.isActive) "Active" else "Inactive",
                        color = if (member.isActive) extendedColors.paid else extendedColors.unpaid,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }

                IconButton(
                    onClick = onShareStatement,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share WhatsApp Statement",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
