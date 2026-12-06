-- NIST Cybersecurity Framework (CSF) 2.0 Core: 6 Functions, 22 Categories, 106 Subcategories.
-- Source: NIST CSWP 29, The NIST Cybersecurity Framework (CSF) 2.0, February 26, 2024,
-- Appendix A, https://doi.org/10.6028/NIST.CSWP.29. Identifiers and text are copied from it verbatim.

INSERT INTO frameworks (code, name, version, description, custom)
VALUES ('NIST_CSF', 'NIST Cybersecurity Framework (CSF)', '2.0',
        'NIST CSWP 29 (February 26, 2024). Core Functions, Categories and Subcategories.', false)
ON CONFLICT (code) DO NOTHING;

-- Functions
INSERT INTO framework_sections (framework_id, parent_id, ref, name, description, sort_order)
SELECT f.id, NULL, v.ref, v.name, v.description, v.sort_order
FROM frameworks f
JOIN (VALUES
    ('GV', 'Govern', 'The organization’s cybersecurity risk management strategy, expectations, and policy are established, communicated, and monitored', 1),
    ('ID', 'Identify', 'The organization’s current cybersecurity risks are understood', 2),
    ('PR', 'Protect', 'Safeguards to manage the organization’s cybersecurity risks are used', 3),
    ('DE', 'Detect', 'Possible cybersecurity attacks and compromises are found and analyzed', 4),
    ('RS', 'Respond', 'Actions regarding a detected cybersecurity incident are taken', 5),
    ('RC', 'Recover', 'Assets and operations affected by a cybersecurity incident are restored', 6)
) AS v (ref, name, description, sort_order) ON true
WHERE f.code = 'NIST_CSF';

-- Categories
INSERT INTO framework_sections (framework_id, parent_id, ref, name, description, sort_order)
SELECT f.id, p.id, v.ref, v.name, v.description, v.sort_order
FROM frameworks f
JOIN (VALUES
    ('GV.OC', 'Organizational Context', 'The circumstances — mission, stakeholder expectations, dependencies, and legal, regulatory, and contractual requirements — surrounding the organization’s cybersecurity risk management decisions are understood', 1),
    ('GV.RM', 'Risk Management Strategy', 'The organization’s priorities, constraints, risk tolerance and appetite statements, and assumptions are established, communicated, and used to support operational risk decisions', 2),
    ('GV.RR', 'Roles, Responsibilities, and Authorities', 'Cybersecurity roles, responsibilities, and authorities to foster accountability, performance assessment, and continuous improvement are established and communicated', 3),
    ('GV.PO', 'Policy', 'Organizational cybersecurity policy is established, communicated, and enforced', 4),
    ('GV.OV', 'Oversight', 'Results of organization-wide cybersecurity risk management activities and performance are used to inform, improve, and adjust the risk management strategy', 5),
    ('GV.SC', 'Cybersecurity Supply Chain Risk Management', 'Cyber supply chain risk management processes are identified, established, managed, monitored, and improved by organizational stakeholders', 6),
    ('ID.AM', 'Asset Management', 'Assets (e.g., data, hardware, software, systems, facilities, services, people) that enable the organization to achieve business purposes are identified and managed consistent with their relative importance to organizational objectives and the organization’s risk strategy', 7),
    ('ID.RA', 'Risk Assessment', 'The cybersecurity risk to the organization, assets, and individuals is understood by the organization', 8),
    ('ID.IM', 'Improvement', 'Improvements to organizational cybersecurity risk management processes, procedures and activities are identified across all CSF Functions', 9),
    ('PR.AA', 'Identity Management, Authentication, and Access Control', 'Access to physical and logical assets is limited to authorized users, services, and hardware and managed commensurate with the assessed risk of unauthorized access', 10),
    ('PR.AT', 'Awareness and Training', 'The organization’s personnel are provided with cybersecurity awareness and training so that they can perform their cybersecurity-related tasks', 11),
    ('PR.DS', 'Data Security', 'Data are managed consistent with the organization’s risk strategy to protect the confidentiality, integrity, and availability of information', 12),
    ('PR.PS', 'Platform Security', 'The hardware, software (e.g., firmware, operating systems, applications), and services of physical and virtual platforms are managed consistent with the organization’s risk strategy to protect their confidentiality, integrity, and availability', 13),
    ('PR.IR', 'Technology Infrastructure Resilience', 'Security architectures are managed with the organization’s risk strategy to protect asset confidentiality, integrity, and availability, and organizational resilience', 14),
    ('DE.CM', 'Continuous Monitoring', 'Assets are monitored to find anomalies, indicators of compromise, and other potentially adverse events', 15),
    ('DE.AE', 'Adverse Event Analysis', 'Anomalies, indicators of compromise, and other potentially adverse events are analyzed to characterize the events and detect cybersecurity incidents', 16),
    ('RS.MA', 'Incident Management', 'Responses to detected cybersecurity incidents are managed', 17),
    ('RS.AN', 'Incident Analysis', 'Investigations are conducted to ensure effective response and support forensics and recovery activities', 18),
    ('RS.CO', 'Incident Response Reporting and Communication', 'Response activities are coordinated with internal and external stakeholders as required by laws, regulations, or policies', 19),
    ('RS.MI', 'Incident Mitigation', 'Activities are performed to prevent expansion of an event and mitigate its effects', 20),
    ('RC.RP', 'Incident Recovery Plan Execution', 'Restoration activities are performed to ensure operational availability of systems and services affected by cybersecurity incidents', 21),
    ('RC.CO', 'Incident Recovery Communication', 'Restoration activities are coordinated with internal and external parties', 22)
) AS v (ref, name, description, sort_order) ON true
JOIN framework_sections p ON p.framework_id = f.id AND p.ref = split_part(v.ref, '.', 1)
WHERE f.code = 'NIST_CSF';

-- Subcategories
INSERT INTO requirements (framework_id, section_id, clause_ref, title, sort_order)
SELECT f.id, s.id, v.clause_ref, v.title, v.sort_order
FROM frameworks f
JOIN (VALUES
    ('GV.OC-01', 'The organizational mission is understood and informs cybersecurity risk management', 1),
    ('GV.OC-02', 'Internal and external stakeholders are understood, and their needs and expectations regarding cybersecurity risk management are understood and considered', 2),
    ('GV.OC-03', 'Legal, regulatory, and contractual requirements regarding cybersecurity — including privacy and civil liberties obligations — are understood and managed', 3),
    ('GV.OC-04', 'Critical objectives, capabilities, and services that external stakeholders depend on or expect from the organization are understood and communicated', 4),
    ('GV.OC-05', 'Outcomes, capabilities, and services that the organization depends on are understood and communicated', 5),
    ('GV.RM-01', 'Risk management objectives are established and agreed to by organizational stakeholders', 6),
    ('GV.RM-02', 'Risk appetite and risk tolerance statements are established, communicated, and maintained', 7),
    ('GV.RM-03', 'Cybersecurity risk management activities and outcomes are included in enterprise risk management processes', 8),
    ('GV.RM-04', 'Strategic direction that describes appropriate risk response options is established and communicated', 9),
    ('GV.RM-05', 'Lines of communication across the organization are established for cybersecurity risks, including risks from suppliers and other third parties', 10),
    ('GV.RM-06', 'A standardized method for calculating, documenting, categorizing, and prioritizing cybersecurity risks is established and communicated', 11),
    ('GV.RM-07', 'Strategic opportunities (i.e., positive risks) are characterized and are included in organizational cybersecurity risk discussions', 12),
    ('GV.RR-01', 'Organizational leadership is responsible and accountable for cybersecurity risk and fosters a culture that is risk-aware, ethical, and continually improving', 13),
    ('GV.RR-02', 'Roles, responsibilities, and authorities related to cybersecurity risk management are established, communicated, understood, and enforced', 14),
    ('GV.RR-03', 'Adequate resources are allocated commensurate with the cybersecurity risk strategy, roles, responsibilities, and policies', 15),
    ('GV.RR-04', 'Cybersecurity is included in human resources practices', 16),
    ('GV.PO-01', 'Policy for managing cybersecurity risks is established based on organizational context, cybersecurity strategy, and priorities and is communicated and enforced', 17),
    ('GV.PO-02', 'Policy for managing cybersecurity risks is reviewed, updated, communicated, and enforced to reflect changes in requirements, threats, technology, and organizational mission', 18),
    ('GV.OV-01', 'Cybersecurity risk management strategy outcomes are reviewed to inform and adjust strategy and direction', 19),
    ('GV.OV-02', 'The cybersecurity risk management strategy is reviewed and adjusted to ensure coverage of organizational requirements and risks', 20),
    ('GV.OV-03', 'Organizational cybersecurity risk management performance is evaluated and reviewed for adjustments needed', 21),
    ('GV.SC-01', 'A cybersecurity supply chain risk management program, strategy, objectives, policies, and processes are established and agreed to by organizational stakeholders', 22),
    ('GV.SC-02', 'Cybersecurity roles and responsibilities for suppliers, customers, and partners are established, communicated, and coordinated internally and externally', 23),
    ('GV.SC-03', 'Cybersecurity supply chain risk management is integrated into cybersecurity and enterprise risk management, risk assessment, and improvement processes', 24),
    ('GV.SC-04', 'Suppliers are known and prioritized by criticality', 25),
    ('GV.SC-05', 'Requirements to address cybersecurity risks in supply chains are established, prioritized, and integrated into contracts and other types of agreements with suppliers and other relevant third parties', 26),
    ('GV.SC-06', 'Planning and due diligence are performed to reduce risks before entering into formal supplier or other third-party relationships', 27),
    ('GV.SC-07', 'The risks posed by a supplier, their products and services, and other third parties are understood, recorded, prioritized, assessed, responded to, and monitored over the course of the relationship', 28),
    ('GV.SC-08', 'Relevant suppliers and other third parties are included in incident planning, response, and recovery activities', 29),
    ('GV.SC-09', 'Supply chain security practices are integrated into cybersecurity and enterprise risk management programs, and their performance is monitored throughout the technology product and service life cycle', 30),
    ('GV.SC-10', 'Cybersecurity supply chain risk management plans include provisions for activities that occur after the conclusion of a partnership or service agreement', 31),
    ('ID.AM-01', 'Inventories of hardware managed by the organization are maintained', 32),
    ('ID.AM-02', 'Inventories of software, services, and systems managed by the organization are maintained', 33),
    ('ID.AM-03', 'Representations of the organization’s authorized network communication and internal and external network data flows are maintained', 34),
    ('ID.AM-04', 'Inventories of services provided by suppliers are maintained', 35),
    ('ID.AM-05', 'Assets are prioritized based on classification, criticality, resources, and impact on the mission', 36),
    ('ID.AM-07', 'Inventories of data and corresponding metadata for designated data types are maintained', 37),
    ('ID.AM-08', 'Systems, hardware, software, services, and data are managed throughout their life cycles', 38),
    ('ID.RA-01', 'Vulnerabilities in assets are identified, validated, and recorded', 39),
    ('ID.RA-02', 'Cyber threat intelligence is received from information sharing forums and sources', 40),
    ('ID.RA-03', 'Internal and external threats to the organization are identified and recorded', 41),
    ('ID.RA-04', 'Potential impacts and likelihoods of threats exploiting vulnerabilities are identified and recorded', 42),
    ('ID.RA-05', 'Threats, vulnerabilities, likelihoods, and impacts are used to understand inherent risk and inform risk response prioritization', 43),
    ('ID.RA-06', 'Risk responses are chosen, prioritized, planned, tracked, and communicated', 44),
    ('ID.RA-07', 'Changes and exceptions are managed, assessed for risk impact, recorded, and tracked', 45),
    ('ID.RA-08', 'Processes for receiving, analyzing, and responding to vulnerability disclosures are established', 46),
    ('ID.RA-09', 'The authenticity and integrity of hardware and software are assessed prior to acquisition and use', 47),
    ('ID.RA-10', 'Critical suppliers are assessed prior to acquisition', 48),
    ('ID.IM-01', 'Improvements are identified from evaluations', 49),
    ('ID.IM-02', 'Improvements are identified from security tests and exercises, including those done in coordination with suppliers and relevant third parties', 50),
    ('ID.IM-03', 'Improvements are identified from execution of operational processes, procedures, and activities', 51),
    ('ID.IM-04', 'Incident response plans and other cybersecurity plans that affect operations are established, communicated, maintained, and improved', 52),
    ('PR.AA-01', 'Identities and credentials for authorized users, services, and hardware are managed by the organization', 53),
    ('PR.AA-02', 'Identities are proofed and bound to credentials based on the context of interactions', 54),
    ('PR.AA-03', 'Users, services, and hardware are authenticated', 55),
    ('PR.AA-04', 'Identity assertions are protected, conveyed, and verified', 56),
    ('PR.AA-05', 'Access permissions, entitlements, and authorizations are defined in a policy, managed, enforced, and reviewed, and incorporate the principles of least privilege and separation of duties', 57),
    ('PR.AA-06', 'Physical access to assets is managed, monitored, and enforced commensurate with risk', 58),
    ('PR.AT-01', 'Personnel are provided with awareness and training so that they possess the knowledge and skills to perform general tasks with cybersecurity risks in mind', 59),
    ('PR.AT-02', 'Individuals in specialized roles are provided with awareness and training so that they possess the knowledge and skills to perform relevant tasks with cybersecurity risks in mind', 60),
    ('PR.DS-01', 'The confidentiality, integrity, and availability of data-at-rest are protected', 61),
    ('PR.DS-02', 'The confidentiality, integrity, and availability of data-in-transit are protected', 62),
    ('PR.DS-10', 'The confidentiality, integrity, and availability of data-in-use are protected', 63),
    ('PR.DS-11', 'Backups of data are created, protected, maintained, and tested', 64),
    ('PR.PS-01', 'Configuration management practices are established and applied', 65),
    ('PR.PS-02', 'Software is maintained, replaced, and removed commensurate with risk', 66),
    ('PR.PS-03', 'Hardware is maintained, replaced, and removed commensurate with risk', 67),
    ('PR.PS-04', 'Log records are generated and made available for continuous monitoring', 68),
    ('PR.PS-05', 'Installation and execution of unauthorized software are prevented', 69),
    ('PR.PS-06', 'Secure software development practices are integrated, and their performance is monitored throughout the software development life cycle', 70),
    ('PR.IR-01', 'Networks and environments are protected from unauthorized logical access and usage', 71),
    ('PR.IR-02', 'The organization’s technology assets are protected from environmental threats', 72),
    ('PR.IR-03', 'Mechanisms are implemented to achieve resilience requirements in normal and adverse situations', 73),
    ('PR.IR-04', 'Adequate resource capacity to ensure availability is maintained', 74),
    ('DE.CM-01', 'Networks and network services are monitored to find potentially adverse events', 75),
    ('DE.CM-02', 'The physical environment is monitored to find potentially adverse events', 76),
    ('DE.CM-03', 'Personnel activity and technology usage are monitored to find potentially adverse events', 77),
    ('DE.CM-06', 'External service provider activities and services are monitored to find potentially adverse events', 78),
    ('DE.CM-09', 'Computing hardware and software, runtime environments, and their data are monitored to find potentially adverse events', 79),
    ('DE.AE-02', 'Potentially adverse events are analyzed to better understand associated activities', 80),
    ('DE.AE-03', 'Information is correlated from multiple sources', 81),
    ('DE.AE-04', 'The estimated impact and scope of adverse events are understood', 82),
    ('DE.AE-06', 'Information on adverse events is provided to authorized staff and tools', 83),
    ('DE.AE-07', 'Cyber threat intelligence and other contextual information are integrated into the analysis', 84),
    ('DE.AE-08', 'Incidents are declared when adverse events meet the defined incident criteria', 85),
    ('RS.MA-01', 'The incident response plan is executed in coordination with relevant third parties once an incident is declared', 86),
    ('RS.MA-02', 'Incident reports are triaged and validated', 87),
    ('RS.MA-03', 'Incidents are categorized and prioritized', 88),
    ('RS.MA-04', 'Incidents are escalated or elevated as needed', 89),
    ('RS.MA-05', 'The criteria for initiating incident recovery are applied', 90),
    ('RS.AN-03', 'Analysis is performed to establish what has taken place during an incident and the root cause of the incident', 91),
    ('RS.AN-06', 'Actions performed during an investigation are recorded, and the records’ integrity and provenance are preserved', 92),
    ('RS.AN-07', 'Incident data and metadata are collected, and their integrity and provenance are preserved', 93),
    ('RS.AN-08', 'An incident’s magnitude is estimated and validated', 94),
    ('RS.CO-02', 'Internal and external stakeholders are notified of incidents', 95),
    ('RS.CO-03', 'Information is shared with designated internal and external stakeholders', 96),
    ('RS.MI-01', 'Incidents are contained', 97),
    ('RS.MI-02', 'Incidents are eradicated', 98),
    ('RC.RP-01', 'The recovery portion of the incident response plan is executed once initiated from the incident response process', 99),
    ('RC.RP-02', 'Recovery actions are selected, scoped, prioritized, and performed', 100),
    ('RC.RP-03', 'The integrity of backups and other restoration assets is verified before using them for restoration', 101),
    ('RC.RP-04', 'Critical mission functions and cybersecurity risk management are considered to establish post-incident operational norms', 102),
    ('RC.RP-05', 'The integrity of restored assets is verified, systems and services are restored, and normal operating status is confirmed', 103),
    ('RC.RP-06', 'The end of incident recovery is declared based on criteria, and incident-related documentation is completed', 104),
    ('RC.CO-03', 'Recovery activities and progress in restoring operational capabilities are communicated to designated internal and external stakeholders', 105),
    ('RC.CO-04', 'Public updates on incident recovery are shared using approved methods and messaging', 106)
) AS v (clause_ref, title, sort_order) ON true
JOIN framework_sections s ON s.framework_id = f.id AND s.ref = split_part(v.clause_ref, '-', 1)
WHERE f.code = 'NIST_CSF'
ON CONFLICT (framework_id, clause_ref) DO NOTHING;
